package com.spldeolin.allison1875.persistencegenerator.util;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 列注释中枚举声明指令的解析工具。
 *
 * <p>指令语法：{@code @enum <枚举类全限定名>}，可出现在列注释的任意位置，
 * 例如 {@code COMMENT '订单状态 @enum com.example.enums.OrderStatusEnum'}。
 *
 * @author Deolin 2026-12-09
 */
public class EnumCommentUtils {

    private static final Pattern ENUM_DIRECTIVE = Pattern.compile(
            "@enum\\s+([A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)*)");

    private EnumCommentUtils() {
        throw new UnsupportedOperationException("Never instantiate me.");
    }

    /**
     * 提取注释中的枚举类全限定名
     */
    public static Optional<String> extractEnumQualifier(String comment) {
        if (comment == null) {
            return Optional.empty();
        }
        Matcher matcher = ENUM_DIRECTIVE.matcher(comment);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    /**
     * 移除注释中的枚举声明指令，并去除首尾空白
     */
    public static String stripEnumDirective(String comment) {
        if (comment == null) {
            return null;
        }
        return ENUM_DIRECTIVE.matcher(comment).replaceAll("").trim();
    }

}
