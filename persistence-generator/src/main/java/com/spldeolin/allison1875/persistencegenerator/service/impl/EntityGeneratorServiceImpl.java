package com.spldeolin.allison1875.persistencegenerator.service.impl;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.spldeolin.allison1875.common.config.Config;
import com.spldeolin.allison1875.common.config.DomainContext;
import com.spldeolin.allison1875.common.constant.BaseConstant;
import com.spldeolin.allison1875.common.dto.DataModelArg;
import com.spldeolin.allison1875.common.dto.DataModelGeneration;
import com.spldeolin.allison1875.common.dto.FieldArg;
import com.spldeolin.allison1875.common.enums.FileExistenceResolutionEnum;
import com.spldeolin.allison1875.common.service.DataModelService;
import com.spldeolin.allison1875.persistencegenerator.dto.TableAnalysisDTO;
import com.spldeolin.allison1875.persistencegenerator.facade.dto.PropertyDTO;
import com.spldeolin.allison1875.persistencegenerator.service.EntityGeneratorService;
import lombok.extern.slf4j.Slf4j;

/**
 * @author Deolin 2020-07-18
 */
@Singleton
@Slf4j
public class EntityGeneratorServiceImpl implements EntityGeneratorService {

    @Inject
    private Config config;

    @Inject
    private DataModelService dataModelGeneratorService;

    @Override
    public DataModelGeneration generateEntity(TableAnalysisDTO persistence) {
        DataModelArg arg = new DataModelArg();
        arg.setSourceRoot(DomainContext.get().getPersistenceSourceRoot());
        arg.setPackageName(DomainContext.get().getEntityPackage());
        arg.setClassName(persistence.getEntityName());
        arg.setDescription(concatEntityDescription(persistence));
        arg.setAuthor(config.getAuthor());
        arg.setMoreOperation((cu, dataModel) -> {
        });
        for (PropertyDTO property : persistence.getProperties()) {
            FieldArg fieldArg = new FieldArg();
            fieldArg.setDescription(cancatPropertyDescription(property));
            fieldArg.setTypeQualifier(property.getJavaType().getQualifier());
            fieldArg.setFieldName(property.getPropertyName());
            arg.getFieldArgs().add(fieldArg);
        }
        arg.setDataModelExistenceResolution(FileExistenceResolutionEnum.OVERWRITE);
        return dataModelGeneratorService.generateDataModel(arg);
    }

    private String concatEntityDescription(TableAnalysisDTO persistence) {
        String result = persistence.getDescrption() + BaseConstant.JAVA_DOC_NEW_LINE + persistence.getTableName();
        if (config.getEnableNoModifyAnnounce()) {
            result += BaseConstant.JAVA_DOC_NEW_LINE;
            result += BaseConstant.JAVA_DOC_NEW_LINE + BaseConstant.NO_MODIFY_ANNOUNCE;
        }
        return result;
    }

    private String cancatPropertyDescription(PropertyDTO property) {
        String result = property.getDescription();
        result += BaseConstant.JAVA_DOC_NEW_LINE + property.getColumnName();
        if (property.getLength() != null && property.getLength() != 0) {
            result += BaseConstant.JAVA_DOC_NEW_LINE + "长度：" + property.getLength();
        }
        if (property.getNotnull()) {
            result += BaseConstant.JAVA_DOC_NEW_LINE + "不能为null";
        }
        if (property.getDefaultValue() != null) {
            String defaultV = property.getDefaultValue();
            if (!"CURRENT_TIMESTAMP".equals(defaultV)) {
                defaultV = "'" + defaultV + "'";
            }
            result += BaseConstant.JAVA_DOC_NEW_LINE + "默认：" + defaultV;
        }
        return result;
    }

}