package com.spldeolin.allison1875.persistencegenerator.exception;

import com.spldeolin.allison1875.common.exception.Allison1875Exception;

/**
 * 忽略通配符命中了持久层生成所依赖的列（主键、逻辑删除列）时抛出。
 *
 * @author Deolin 2026-12-04
 */
public class IgnoredRequiredColumnException extends Allison1875Exception {

    private static final long serialVersionUID = 8953606238315382257L;

    public IgnoredRequiredColumnException(String message) {
        super(message);
    }

}
