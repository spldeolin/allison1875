package com.spldeolin.allison1875.persistencegenerator.service.impl;

import static com.spldeolin.allison1875.common.util.StaticJavaParserUtils.parseMethodDeclaration;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.utils.CodeGenerationUtils;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.spldeolin.allison1875.common.config.Config;
import com.spldeolin.allison1875.common.config.DomainContext;
import com.spldeolin.allison1875.common.exception.Allison1875Exception;
import com.spldeolin.allison1875.common.service.ImportExprService;
import com.spldeolin.allison1875.common.util.CompilationUnitUtils;
import com.spldeolin.allison1875.common.util.JavadocUtils;
import com.spldeolin.allison1875.common.util.MoreStringUtils;
import com.spldeolin.allison1875.persistencegenerator.dto.TableAnalysisDTO;
import com.spldeolin.allison1875.persistencegenerator.facade.dto.PropertyDTO;
import com.spldeolin.allison1875.persistencegenerator.service.TypeHandlerGeneratorService;
import lombok.extern.slf4j.Slf4j;

/**
 * @author Deolin 2026-12-09
 */
@Singleton
@Slf4j
public class TypeHandlerGeneratorServiceImpl implements TypeHandlerGeneratorService {

    private static final String TYPE_HANDLER_PACKAGE_SUFFIX = ".typehandler";

    @Inject
    private Config config;

    @Inject
    private ImportExprService importExprService;

    @Override
    public void generateTypeHandlers(List<TableAnalysisDTO> tableAnalyses) {
        Map<String/*typeHandler qualifier*/, String/*enum qualifier*/> typeHandlers = new LinkedHashMap<>();
        for (TableAnalysisDTO tableAnalysis : tableAnalyses) {
            for (PropertyDTO property : tableAnalysis.getProperties()) {
                if (property.getTypeHandler() == null) {
                    continue;
                }
                String enumQualifier = property.getJavaType().getQualifier();
                String previous = typeHandlers.putIfAbsent(property.getTypeHandler(), enumQualifier);
                if (previous != null && !previous.equals(enumQualifier)) {
                    throw new Allison1875Exception(String.format(
                            "TypeHandler类名冲突，%s与%s都映射为%s，请为枚举类使用不同的SimpleName",
                            previous, enumQualifier, property.getTypeHandler()));
                }
            }
        }

        for (Map.Entry<String, String> entry : typeHandlers.entrySet()) {
            generateTypeHandler(entry.getKey(), entry.getValue());
        }
    }

    private void generateTypeHandler(String typeHandlerQualifier, String enumQualifier) {
        String typeHandlerPackage = DomainContext.get().getEntityPackage() + TYPE_HANDLER_PACKAGE_SUFFIX;
        String typeHandlerSimpleName = MoreStringUtils.splitAndGetLastPart(typeHandlerQualifier, ".");
        String enumSimpleName = MoreStringUtils.splitAndGetLastPart(enumQualifier, ".");
        Path path = CodeGenerationUtils.fileInPackageAbsolutePath(DomainContext.get().getPersistenceSourceRoot(),
                typeHandlerPackage, typeHandlerSimpleName + ".java");
        if (path.toFile().exists()) {
            log.info("TypeHandler [{}] is exist, skip generation", typeHandlerSimpleName);
            return;
        }

        CompilationUnit cu = new CompilationUnit();
        cu.setStorage(path);
        cu.setPackageDeclaration(typeHandlerPackage);

        ClassOrInterfaceDeclaration coid = new ClassOrInterfaceDeclaration();
        coid.setPublic(true).setName(typeHandlerSimpleName);
        coid.setExtendedTypes(new NodeList<>(StaticJavaParser.parseClassOrInterfaceType(
                "org.apache.ibatis.type.BaseTypeHandler<" + enumQualifier + ">")));
        JavadocUtils.setJavadoc(coid,
                String.format("枚举类%s的MyBatis TypeHandler，以code与数据库列值互相转换", enumQualifier),
                config.getAuthor() + " " + LocalDate.now());

        String codeMethodName = config.getGetEnumCodeMethodName();
        coid.addMember(parseMethodDeclaration(
                "@Override public void setNonNullParameter(java.sql.PreparedStatement ps, int i, %s parameter, "
                        + "org.apache.ibatis.type.JdbcType jdbcType) throws java.sql.SQLException "
                        + "{ ps.setObject(i, parameter.%s()); }", enumSimpleName, codeMethodName));
        coid.addMember(parseMethodDeclaration(
                "@Override public %s getNullableResult(java.sql.ResultSet rs, String columnName) "
                        + "throws java.sql.SQLException { return of(rs.getObject(columnName)); }", enumSimpleName));
        coid.addMember(parseMethodDeclaration(
                "@Override public %s getNullableResult(java.sql.ResultSet rs, int columnIndex) "
                        + "throws java.sql.SQLException { return of(rs.getObject(columnIndex)); }", enumSimpleName));
        coid.addMember(parseMethodDeclaration(
                "@Override public %s getNullableResult(java.sql.CallableStatement cs, int columnIndex) "
                        + "throws java.sql.SQLException { return of(cs.getObject(columnIndex)); }", enumSimpleName));
        coid.addMember(parseMethodDeclaration(
                "private %s of(Object code) { if (code == null) { return null; } "
                        + "for (%s anEnum : %s.values()) { "
                        + "if (anEnum.%s() != null && String.valueOf(anEnum.%s()).equals(String.valueOf(code))) "
                        + "{ return anEnum; } } return null; }",
                enumSimpleName, enumSimpleName, enumSimpleName, codeMethodName, codeMethodName));

        cu.addType(coid);
        importExprService.extractQualifiedTypeToImport(cu);
        CompilationUnitUtils.writeJava(cu);
    }

}
