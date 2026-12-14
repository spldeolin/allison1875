package com.spldeolin.allison1875.persistencegenerator.service.impl;


import static com.spldeolin.allison1875.common.util.StaticJavaParserUtils.parseAnnotation;
import static com.spldeolin.allison1875.common.util.StaticJavaParserUtils.parseParameter;
import static com.spldeolin.allison1875.common.util.StaticJavaParserUtils.parseType;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.atteo.evo.inflector.English;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.javadoc.Javadoc;
import com.github.javaparser.javadoc.JavadocBlockTag;
import com.github.javaparser.javadoc.JavadocBlockTag.Type;
import com.github.javaparser.utils.CodeGenerationUtils;
import com.google.common.base.MoreObjects;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.spldeolin.allison1875.common.config.Config;
import com.spldeolin.allison1875.common.config.DomainContext;
import com.spldeolin.allison1875.common.constant.BaseConstant;
import com.spldeolin.allison1875.common.dto.DataModelGeneration;
import com.spldeolin.allison1875.common.exception.Allison1875Exception;
import com.spldeolin.allison1875.common.service.AntiDuplicationService;
import com.spldeolin.allison1875.common.util.CollectionUtils;
import com.spldeolin.allison1875.common.util.CompilationUnitUtils;
import com.spldeolin.allison1875.common.util.JavadocUtils;
import com.spldeolin.allison1875.common.util.MoreStringUtils;
import com.spldeolin.allison1875.persistencegenerator.dto.DeleteByIndexMethodDTO;
import com.spldeolin.allison1875.persistencegenerator.dto.DetectOrGenerateMapperRetval;
import com.spldeolin.allison1875.persistencegenerator.dto.GenerateMethodToMapperArgs;
import com.spldeolin.allison1875.persistencegenerator.dto.QueryByIndexMethodDTO;
import com.spldeolin.allison1875.persistencegenerator.dto.TableAnalysisDTO;
import com.spldeolin.allison1875.persistencegenerator.facade.dto.PropertyDTO;
import com.spldeolin.allison1875.persistencegenerator.service.MapperCoidService;
import lombok.extern.slf4j.Slf4j;

/**
 * @author Deolin 2020-08-13
 */
@Slf4j
@Singleton
public class MapperCoidServiceImpl implements MapperCoidService {

    @Inject
    private Config config;

    @Inject
    private AntiDuplicationService antiDuplicationService;

    @Override
    public DetectOrGenerateMapperRetval detectOrGenerateMapper(TableAnalysisDTO persistence,
            DataModelGeneration dataModelGeneration) {

        // find
        List<MethodDeclaration> customMethods = Lists.newArrayList();
        String mapperQualifier = DomainContext.get().getMapperPackage() + "." + persistence.getMapperName();
        Optional<CompilationUnit> opt = CompilationUnitUtils.tryFindCu(DomainContext.get().getPersistenceSourceRoot(),
                mapperQualifier);
        ClassOrInterfaceDeclaration mapper;
        if (opt.isPresent()) {
            Optional<TypeDeclaration<?>> primaryType = opt.get().getPrimaryType();
            if (!primaryType.isPresent()) {
                throw new IllegalStateException("primaryType absent.");
            }
            mapper = primaryType.get().asClassOrInterfaceDeclaration();
            if (!mapper.isInterface()) {
                throw new IllegalStateException("primaryType is not a interface.");
            }
            ensureMapperAnnotation(mapper);

            // 删除Mapper中所有声明了NoModifyAnnounce的方法
            for (MethodDeclaration method : mapper.getMethods()) {
                if (JavadocUtils.getDescription(method).contains(BaseConstant.NO_MODIFY_ANNOUNCE)) {
                    method.remove();
                }
            }

            customMethods = Lists.newArrayList(mapper.getMethods());
            customMethods.forEach(MethodDeclaration::remove);
        } else {

            // create
            log.info("mapper is absent, create it, [{}]", mapperQualifier);
            CompilationUnit cu = new CompilationUnit();
            cu.setStorage(CodeGenerationUtils.fileInPackageAbsolutePath(DomainContext.get().getPersistenceSourceRoot(),
                    DomainContext.get().getMapperPackage(), persistence.getMapperName() + ".java"));
            cu.setPackageDeclaration(DomainContext.get().getMapperPackage());
            mapper = new ClassOrInterfaceDeclaration();
            String comment = concatMapperDescription(persistence);
            Javadoc javadoc = JavadocUtils.setJavadoc(mapper, comment, config.getAuthor() + " " + LocalDate.now());
            javadoc.addBlockTag(new JavadocBlockTag(Type.SEE, dataModelGeneration.getDtoName()));
            mapper.setPublic(true).setInterface(true).setName(persistence.getMapperName());
            mapper.setInterface(true);
            ensureMapperAnnotation(mapper);
            cu.addType(mapper);
        }

        DetectOrGenerateMapperRetval result = new DetectOrGenerateMapperRetval();
        result.setMapper(mapper);
        result.setMapperCu(mapper.findCompilationUnit()
                .orElseThrow(() -> new Allison1875Exception("cannot find cu for " + mapper.getName())));
        result.getCustomMethods().addAll(customMethods);
        return result;
    }

    private String concatMapperDescription(TableAnalysisDTO persistence) {
        return persistence.getDescrption() + BaseConstant.JAVA_DOC_NEW_LINE + persistence.getTableName()
                + BaseConstant.JAVA_DOC_NEW_LINE + BaseConstant.JAVA_DOC_NEW_LINE
                + "SQL约定：状态等大小写敏感的值一律以#{param}绑定传入，禁止在SQL文本中写字符串字面量（部分国产库的方言插件会小写化SQL文本）；"
                + "自增列不得显式插入；分页使用LIMIT offset, count。";
    }

    @Override
    public String generateBatchInsertEvenNullMethodToMapper(GenerateMethodToMapperArgs args) {
        String methodName = antiDuplicationService.getNewMethodNameIfExist("batchInsertEvenNull", args.getMapper());
        MethodDeclaration insert = new MethodDeclaration();
        String comment = concatMapperMethodComment(args.getTableAnalysisDTO(),
                "批量插入，为null的属性会被作为null插入；自增列由数据库生成，不参与插入");
        insert.setJavadocComment(comment);
        insert.setType(PrimitiveType.intType());
        insert.setName(methodName);
        insert.addParameter(parseParameter(
                "@org.apache.ibatis.annotations.Param(\"entities\") List<" + args.getEntityGeneration()
                        .getDtoQualifier() + "> entities"));
        insert.setBody(null);
        args.getMapper().getMembers().addLast(insert);
        return methodName;
    }

    @Override
    public String generateBatchInsertMethodToMapper(GenerateMethodToMapperArgs args) {
        String methodName = antiDuplicationService.getNewMethodNameIfExist("batchInsert", args.getMapper());
        MethodDeclaration insert = new MethodDeclaration();
        String comment = concatMapperMethodComment(args.getTableAnalysisDTO(),
                "批量插入；以分号拼接多条INSERT语句，要求连接允许多语句（MySQL需allowMultiQueries=true），"
                        + "目标库不支持时改用insert或ExecutorType.BATCH");
        insert.setJavadocComment(comment);
        insert.setType(PrimitiveType.intType());
        insert.setName(methodName);
        insert.addParameter(parseParameter(
                "@org.apache.ibatis.annotations.Param(\"entities\") List<" + args.getEntityGeneration()
                        .getDtoQualifier() + "> entities"));
        insert.setBody(null);
        args.getMapper().getMembers().addLast(insert);
        return methodName;
    }

    @Override
    public String generateInsertMethodToMapper(GenerateMethodToMapperArgs args) {
        String methodName = antiDuplicationService.getNewMethodNameIfExist("insert", args.getMapper());
        MethodDeclaration insert = new MethodDeclaration();
        String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "插入");
        insert.setJavadocComment(comment);
        insert.setType(PrimitiveType.intType());
        insert.setName(methodName);
        insert.addParameter(args.getEntityGeneration().getDtoQualifier(), "entity");
        insert.setBody(null);
        args.getMapper().getMembers().addLast(insert);
        return methodName;
    }

    @Override
    public String generateListAllMethodToMapper(GenerateMethodToMapperArgs args) {
        String methodName = null;
        // 无索引表才支持listAll
        if (CollectionUtils.isEmpty(args.getTableAnalysisDTO().getIndices())) {
            methodName = antiDuplicationService.getNewMethodNameIfExist("listAll", args.getMapper());
            MethodDeclaration listAll = new MethodDeclaration();
            String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "获取全部");
            listAll.setType(parseType("List<" + args.getEntityGeneration().getDtoQualifier() + ">"));
            listAll.setName(methodName);
            listAll.setJavadocComment(comment);
            listAll.setBody(null);
            args.getMapper().getMembers().addLast(listAll);
        }
        return methodName;
    }

    @Override
    public QueryByIndexMethodDTO generateQueryByBizIdsMethodToMapper(GenerateMethodToMapperArgs args,
            PropertyDTO bizId) {
        String methodName = antiDuplicationService.getNewMethodNameIfExist(
                "queryBy" + English.plural(MoreStringUtils.toUpperCamel(bizId.getPropertyName())), args.getMapper());
        MethodDeclaration queryByIds = new MethodDeclaration();
        String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "根据多个ID查询");
        queryByIds.setType(parseType("java.util.List<" + args.getEntityGeneration().getDtoQualifier() + ">"));
        queryByIds.setName(methodName);
        String varsName = English.plural(MoreStringUtils.toLowerCamel(bizId.getPropertyName()));
        Parameter parameter = parseParameter(
                "@org.apache.ibatis.annotations.Param(\"" + varsName + "\") java.util.List<" + typeName(bizId)
                        + "> " + varsName);
        queryByIds.addParameter(parameter);
        queryByIds.setBody(null);
        queryByIds.setJavadocComment(comment);
        args.getMapper().getMembers().addLast(queryByIds);
        return new QueryByIndexMethodDTO().setMethodName(methodName).setIndexProperties(Lists.newArrayList(bizId));
    }

    @Override
    public QueryByIndexMethodDTO generateQueryByBizIdsEachIdMethodToMapper(GenerateMethodToMapperArgs args,
            PropertyDTO bizId) {
        String methodName = antiDuplicationService.getNewMethodNameIfExist(
                String.format("queryBy%sEach%s", English.plural(MoreStringUtils.toUpperCamel(bizId.getPropertyName())),
                        MoreStringUtils.toUpperCamel(bizId.getPropertyName())), args.getMapper());
        MethodDeclaration queryByIdsEachId = new MethodDeclaration();
        String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "根据多个ID查询，并以ID作为key映射到Map");
        String varName = MoreStringUtils.toLowerCamel(bizId.getPropertyName());
        String pkTypeName = typeName(bizId);
        queryByIdsEachId.addAnnotation(parseAnnotation("@org.apache.ibatis.annotations.MapKey(\"" + varName + "\")"));
        queryByIdsEachId.setType(
                parseType("java.util.Map<" + pkTypeName + ", " + args.getEntityGeneration().getDtoQualifier() + ">"));
        queryByIdsEachId.setName(methodName);
        String varsName = English.plural(varName);
        queryByIdsEachId.addParameter(parseParameter(
                "@org.apache.ibatis.annotations.Param(\"" + varsName + "\") List<" + pkTypeName + "> " + varsName));
        queryByIdsEachId.setBody(null);
        queryByIdsEachId.setJavadocComment(comment);
        args.getMapper().getMembers().addLast(queryByIdsEachId);
        return new QueryByIndexMethodDTO().setMethodName(methodName).setIndexProperties(Lists.newArrayList(bizId));
    }

    @Override
    public String generateQueryByIdMethodToMapper(GenerateMethodToMapperArgs args) {
        String methodName = null;
        if (CollectionUtils.isNotEmpty(args.getTableAnalysisDTO().getIdProperties())) {
            methodName = antiDuplicationService.getNewMethodNameIfExist("queryById", args.getMapper());
            MethodDeclaration queryById = new MethodDeclaration();
            String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "根据ID查询");
            queryById.setType(new ClassOrInterfaceType().setName(args.getEntityGeneration().getDtoQualifier()));
            queryById.setName(methodName);

            if (args.getTableAnalysisDTO().getIdProperties().size() == 1) {
                PropertyDTO onlyPk = Iterables.getOnlyElement(args.getTableAnalysisDTO().getIdProperties());
                String varName = MoreStringUtils.toLowerCamel(onlyPk.getPropertyName());
                Parameter parameter = parseParameter(typeName(onlyPk) + " " + varName);
                queryById.addParameter(parameter);
            } else {
                for (PropertyDTO pk : args.getTableAnalysisDTO().getIdProperties()) {
                    String varName = MoreStringUtils.toLowerCamel(pk.getPropertyName());
                    Parameter parameter = parseParameter(
                            "@org.apache.ibatis.annotations.Param(\"" + varName + "\")" + typeName(pk) + " "
                                    + varName);
                    queryById.addParameter(parameter);
                }
            }
            queryById.setJavadocComment(comment);
            queryById.setBody(null);
            args.getMapper().getMembers().addLast(queryById);
        }
        return methodName;
    }

    @Override
    public String generateQueryByIdsEachIdMethodToMapper(GenerateMethodToMapperArgs args) {
        String methodName = null;
        if (args.getTableAnalysisDTO().getIdProperties().size() == 1) {
            methodName = antiDuplicationService.getNewMethodNameIfExist("queryByIdsEachId", args.getMapper());
            MethodDeclaration queryByIdsEachId = new MethodDeclaration();
            String comment = concatMapperMethodComment(args.getTableAnalysisDTO(),
                    "根据多个ID查询，并以ID作为key映射到Map");
            PropertyDTO onlyPk = Iterables.getOnlyElement(args.getTableAnalysisDTO().getIdProperties());
            String varName = MoreStringUtils.toLowerCamel(onlyPk.getPropertyName());
            String pkTypeName = typeName(onlyPk);
            queryByIdsEachId.addAnnotation(
                    parseAnnotation("@org.apache.ibatis.annotations.MapKey(\"" + varName + "\")"));
            queryByIdsEachId.setType(parseType(
                    "java.util.Map<" + pkTypeName + ", " + args.getEntityGeneration().getDtoQualifier() + ">"));
            queryByIdsEachId.setName(methodName);
            String varsName = English.plural(varName);
            queryByIdsEachId.addParameter(parseParameter(
                    "@org.apache.ibatis.annotations.Param(\"" + varsName + "\") List<" + pkTypeName + "> " + varsName));
            queryByIdsEachId.setBody(null);
            queryByIdsEachId.setJavadocComment(comment);
            args.getMapper().getMembers().addLast(queryByIdsEachId);
        }
        return methodName;
    }

    @Override
    public QueryByIndexMethodDTO generateQueryByIndexMethodToMapper(GenerateMethodToMapperArgs args,
            List<PropertyDTO> indexProperties, Boolean isUnique) {
        String methodName =
                "queryBy" + indexProperties.stream().map(prop -> MoreStringUtils.toUpperCamel(prop.getPropertyName()))
                        .collect(Collectors.joining());
        methodName = antiDuplicationService.getNewMethodNameIfExist(methodName, args.getMapper());
        MethodDeclaration queryByKeys = new MethodDeclaration();
        String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "根据" + indexProperties.stream()
                .map(prop -> "“" + MoreObjects.firstNonNull(prop.getDescription(), prop.getPropertyName()) + "”")
                .collect(Collectors.joining("、")) + "查询数据");
        if (isUnique) {
            queryByKeys.setType(parseType(args.getEntityGeneration().getDtoQualifier()));
        } else {
            queryByKeys.setType(parseType("java.util.List<" + args.getEntityGeneration().getDtoQualifier() + ">"));
        }
        queryByKeys.setName(methodName);
        for (PropertyDTO key : indexProperties) {
            queryByKeys.addParameter(parseParameter(
                    "@org.apache.ibatis.annotations.Param(\"" + key.getPropertyName() + "\") " + key.getJavaType()
                            .getQualifier() + " " + key.getPropertyName()));
        }
        queryByKeys.setBody(null);
        queryByKeys.setJavadocComment(comment);
        args.getMapper().getMembers().addLast(queryByKeys);
        QueryByIndexMethodDTO retval = new QueryByIndexMethodDTO();
        retval.setMethodName(methodName);
        retval.setIndexProperties(indexProperties);
        retval.setIsUnique(isUnique);
        return retval;
    }

    @Override
    public DeleteByIndexMethodDTO generateDeleteByIndexMethodToMapper(GenerateMethodToMapperArgs args,
            List<PropertyDTO> indexProperties) {
        String methodName =
                "deleteBy" + indexProperties.stream().map(prop -> MoreStringUtils.toUpperCamel(prop.getPropertyName()))
                        .collect(Collectors.joining());
        methodName = antiDuplicationService.getNewMethodNameIfExist(methodName, args.getMapper());
        MethodDeclaration deleteByKeys = new MethodDeclaration();
        String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "根据" + indexProperties.stream()
                .map(prop -> "“" + MoreObjects.firstNonNull(prop.getDescription(), prop.getPropertyName()) + "”")
                .collect(Collectors.joining("、")) + "删除数据");
        deleteByKeys.setType(PrimitiveType.intType());
        deleteByKeys.setName(methodName);
        for (PropertyDTO key : indexProperties) {
            deleteByKeys.addParameter(parseParameter(
                    "@org.apache.ibatis.annotations.Param(\"" + key.getPropertyName() + "\") " + key.getJavaType()
                            .getQualifier() + " " + key.getPropertyName()));
        }
        deleteByKeys.setBody(null);
        deleteByKeys.setJavadocComment(comment);
        args.getMapper().getMembers().addLast(deleteByKeys);
        DeleteByIndexMethodDTO retval = new DeleteByIndexMethodDTO();
        retval.setMethodName(methodName);
        retval.setIndexProperties(indexProperties);
        return retval;
    }

    @Override
    public String generateQueryByIdsMethodToMapper(GenerateMethodToMapperArgs args) {
        String methodName = null;
        if (args.getTableAnalysisDTO().getIdProperties().size() == 1) {
            methodName = antiDuplicationService.getNewMethodNameIfExist("queryByIds", args.getMapper());
            MethodDeclaration queryByIds = new MethodDeclaration();
            String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "根据多个ID查询");
            PropertyDTO onlyPk = Iterables.getOnlyElement(args.getTableAnalysisDTO().getIdProperties());
            queryByIds.setType(parseType("java.util.List<" + args.getEntityGeneration().getDtoQualifier() + ">"));
            queryByIds.setName(methodName);
            String varsName = English.plural(MoreStringUtils.toLowerCamel(onlyPk.getPropertyName()));
            Parameter parameter = parseParameter(
                    "@org.apache.ibatis.annotations.Param(\"" + varsName + "\") java.util.List<" + typeName(onlyPk)
                            + "> " + varsName);
            queryByIds.addParameter(parameter);
            queryByIds.setBody(null);
            queryByIds.setJavadocComment(comment);
            args.getMapper().getMembers().addLast(queryByIds);
        }
        return methodName;
    }

    @Override
    public String generateUpdateByIdEvenNullMethodToMapper(GenerateMethodToMapperArgs args) {
        if (args.getTableAnalysisDTO().getIsAllPropertiesNotNull() || CollectionUtils.isEmpty(
                args.getTableAnalysisDTO().getIdProperties())) {
            return null;
        }
        String methodName = antiDuplicationService.getNewMethodNameIfExist("updateByIdEvenNull", args.getMapper());
        MethodDeclaration updateByIdEvenNull = new MethodDeclaration();
        String comment = concatMapperMethodComment(args.getTableAnalysisDTO(),
                "根据ID更新数据，为null属性对应的字段会被更新为null");
        updateByIdEvenNull.setJavadocComment(comment);
        updateByIdEvenNull.setType(PrimitiveType.intType());
        updateByIdEvenNull.setName(methodName);
        updateByIdEvenNull.addParameter(args.getEntityGeneration().getDtoQualifier(), "entity");
        updateByIdEvenNull.setBody(null);
        args.getMapper().getMembers().addLast(updateByIdEvenNull);
        return methodName;
    }

    @Override
    public String generateDeleteByIdMethodToMapper(GenerateMethodToMapperArgs args) {
        if (args.getTableAnalysisDTO().getIdProperties().isEmpty()) {
            return null;
        }
        String methodName = antiDuplicationService.getNewMethodNameIfExist("deleteById", args.getMapper());
        MethodDeclaration deleteById = new MethodDeclaration();
        String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "根据ID删除数据");
        deleteById.setJavadocComment(comment);
        deleteById.setType(PrimitiveType.intType());
        deleteById.setName(methodName);
        if (args.getTableAnalysisDTO().getIdProperties().size() == 1) {
            PropertyDTO onlyPk = Iterables.getOnlyElement(args.getTableAnalysisDTO().getIdProperties());
            String varName = MoreStringUtils.toLowerCamel(onlyPk.getPropertyName());
            Parameter parameter = parseParameter(typeName(onlyPk) + " " + varName);
            deleteById.addParameter(parameter);
        } else {
            for (PropertyDTO pk : args.getTableAnalysisDTO().getIdProperties()) {
                String varName = MoreStringUtils.toLowerCamel(pk.getPropertyName());
                Parameter parameter = parseParameter(
                        "@org.apache.ibatis.annotations.Param(\"" + varName + "\")" + typeName(pk) + " " + varName);
                deleteById.addParameter(parameter);
            }
        }
        deleteById.setBody(null);
        args.getMapper().getMembers().addLast(deleteById);
        return methodName;
    }

    @Override
    public String generateUpdateByIdMethodToMapper(GenerateMethodToMapperArgs args) {
        String methodName = null;
        if (CollectionUtils.isNotEmpty(args.getTableAnalysisDTO().getIdProperties())) {
            methodName = antiDuplicationService.getNewMethodNameIfExist("updateById", args.getMapper());
            MethodDeclaration updateById = new MethodDeclaration();
            String comment = concatMapperMethodComment(args.getTableAnalysisDTO(), "根据ID更新数据，忽略值为null的属性");
            updateById.setJavadocComment(comment);
            updateById.setType(PrimitiveType.intType());
            updateById.setName(methodName);
            updateById.addParameter(args.getEntityGeneration().getDtoQualifier(), "entity");
            updateById.setBody(null);
            args.getMapper().getMembers().addLast(updateById);
        }
        return methodName;
    }

    /**
     * 确保Mapper接口带有@Mapper注解，兼容以注解作为扫描条件的宿主项目
     */
    private void ensureMapperAnnotation(ClassOrInterfaceDeclaration mapper) {
        boolean annotated = mapper.getAnnotations().stream().anyMatch(annotation -> {
            String name = annotation.getNameAsString();
            return "Mapper".equals(name) || "org.apache.ibatis.annotations.Mapper".equals(name);
        });
        if (!annotated) {
            mapper.addAnnotation(parseAnnotation("@org.apache.ibatis.annotations.Mapper"));
        }
    }

    /**
     * 枚举属性在方法签名中使用全限定名，以便extractQualifiedTypeToImport统一抽取import
     */
    private String typeName(PropertyDTO property) {
        return property.getTypeHandler() == null ? property.getJavaType().getSimpleName()
                : property.getJavaType().getQualifier();
    }

    private String concatMapperMethodComment(TableAnalysisDTO persistence, String methodDescription) {
        String result = methodDescription;
        if (config.getEnableNoModifyAnnounce()) {
            result += BaseConstant.JAVA_DOC_NEW_LINE;
            result += BaseConstant.JAVA_DOC_NEW_LINE + BaseConstant.NO_MODIFY_ANNOUNCE;
        }
        return result;
    }

}