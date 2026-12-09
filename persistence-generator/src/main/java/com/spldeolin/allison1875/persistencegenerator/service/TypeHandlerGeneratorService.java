package com.spldeolin.allison1875.persistencegenerator.service;

import java.util.List;
import com.google.inject.ImplementedBy;
import com.spldeolin.allison1875.persistencegenerator.dto.TableAnalysisDTO;
import com.spldeolin.allison1875.persistencegenerator.service.impl.TypeHandlerGeneratorServiceImpl;

/**
 * @author Deolin 2026-12-09
 */
@ImplementedBy(TypeHandlerGeneratorServiceImpl.class)
public interface TypeHandlerGeneratorService {

    /**
     * 为表结构分析结果中出现的枚举列生成专属TypeHandler类
     */
    void generateTypeHandlers(List<TableAnalysisDTO> tableAnalyses);

}
