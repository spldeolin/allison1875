package com.spldeolin.allison1875.common.util;

import java.util.Locale;

/**
 * Glob 通配符工具，支持 *、?、{a,b} 与反斜杠转义。
 *
 * @author Deolin 2026-12-04
 */
public class WildcardUtils {

    private WildcardUtils() {
        throw new UnsupportedOperationException("Never instantiate me.");
    }

    /**
     * 将 glob 转换为等价的完整匹配正则。
     */
    public static String toRegex(String glob) {
        int length = glob.length();
        StringBuilder sb = new StringBuilder(length + 12);
        // Remove beginning and ending * globs because they're useless
//        if (glob.startsWith("*")) {
//            glob = glob.substring(1);
//            length--;
//        }
//        if (glob.endsWith("*")) {
//            glob = glob.substring(0, length - 1);
//        }
        boolean escaping = false;
        int inCurlies = 0;
        for (char currentChar : glob.toCharArray()) {
            switch (currentChar) {
                case '*':
                    if (escaping) {
                        sb.append("\\*");
                    } else {
                        sb.append(".*");
                    }
                    escaping = false;
                    break;
                case '?':
                    if (escaping) {
                        sb.append("\\?");
                    } else {
                        sb.append('.');
                    }
                    escaping = false;
                    break;
                case '.':
                case '(':
                case ')':
                case '+':
                case '|':
                case '^':
                case '$':
                case '@':
                case '%':
                    sb.append('\\');
                    sb.append(currentChar);
                    escaping = false;
                    break;
                case '\\':
                    if (escaping) {
                        sb.append("\\\\");
                        escaping = false;
                    } else {
                        escaping = true;
                    }
                    break;
                case '{':
                    if (escaping) {
                        sb.append("\\{");
                    } else {
                        sb.append('(');
                        inCurlies++;
                    }
                    escaping = false;
                    break;
                case '}':
                    if (inCurlies > 0 && !escaping) {
                        sb.append(')');
                        inCurlies--;
                    } else if (escaping) {
                        sb.append("\\}");
                    } else {
                        sb.append("}");
                    }
                    escaping = false;
                    break;
                case ',':
                    if (inCurlies > 0 && !escaping) {
                        sb.append('|');
                    } else if (escaping) {
                        sb.append("\\,");
                    } else {
                        sb.append(",");
                    }
                    break;
                default:
                    escaping = false;
                    sb.append(currentChar);
            }
        }
        return "^" + sb + "$";
    }

    /**
     * 忽略大小写的 glob 完整匹配。
     */
    public static boolean matchesIgnoreCase(String glob, String text) {
        return text.toLowerCase(Locale.ROOT).matches(toRegex(glob.toLowerCase(Locale.ROOT)));
    }

}
