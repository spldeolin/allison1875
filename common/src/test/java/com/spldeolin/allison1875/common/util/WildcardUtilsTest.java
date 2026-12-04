package com.spldeolin.allison1875.common.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * @author Deolin 2026-12-04
 */
class WildcardUtilsTest {

    @Test
    void matchesStarSuffixIgnoringCase() {
        assertTrue(WildcardUtils.matchesIgnoreCase("bak_*", "bak_remark"));
        assertTrue(WildcardUtils.matchesIgnoreCase("bak_*", "BAK_Remark"));
        assertFalse(WildcardUtils.matchesIgnoreCase("bak_*", "remark_bak"));
    }

    @Test
    void matchesQuestionMarkAsSingleCharacter() {
        assertTrue(WildcardUtils.matchesIgnoreCase("bak_?", "bak_x"));
        assertFalse(WildcardUtils.matchesIgnoreCase("bak_?", "bak_xx"));
    }

    @Test
    void matchesCurlyBranches() {
        assertTrue(WildcardUtils.matchesIgnoreCase("is_{deleted,removed}", "IS_DELETED"));
        assertTrue(WildcardUtils.matchesIgnoreCase("is_{deleted,removed}", "is_removed"));
        assertFalse(WildcardUtils.matchesIgnoreCase("is_{deleted,removed}", "is_deprecated"));
    }

}
