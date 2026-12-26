package com.ds.goroute.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class SocialLocationSourceKeyTest {

    @ParameterizedTest
    @CsvSource({
            "https://www.tiktok.com/@a/video/7512345678901234567?_r=1, tiktok:video:7512345678901234567",
            "https://m.tiktok.com/v/video/7512345678901234567/, tiktok:video:7512345678901234567",
            "https://www.tiktok.com/@a/photo/7512345678901234567, tiktok:video:7512345678901234567",
            "https://www.instagram.com/reel/DAbc_12-x/?igsh=abc, instagram:DAbc_12-x",
            "https://instagr.am/p/DAbc_12-x, instagram:DAbc_12-x",
            "https://www.instagram.com/creator/reel/DAbc_12-x/, instagram:DAbc_12-x",
            "https://www.tiktok.com/@a, tiktok.com/@a",
    })
    void everyLinkToOnePostHasOneKey(String url, String key) {
        assertThat(SocialLocationSourceKey.canonical(url, link -> null)).isEqualTo(key);
    }

    @Test
    void aShortLinkTakesTheKeyOfThePostItLeadsTo() {
        String key = SocialLocationSourceKey.canonical("https://vt.tiktok.com/ZSabc123/",
                link -> "https://www.tiktok.com/@a/video/7512345678901234567?_t=1");

        assertThat(key).isEqualTo("tiktok:video:7512345678901234567");
    }

    @Test
    void aShortLinkThatLeadsNowhereOrOffTikTokKeepsItsOwnKey() {
        assertThat(SocialLocationSourceKey.canonical("https://vt.tiktok.com/ZSabc123/", link -> null))
                .isEqualTo("vt.tiktok.com/ZSabc123");
        assertThat(SocialLocationSourceKey.canonical("https://www.tiktok.com/t/ZSabc123/",
                link -> "https://evil.example/video/7512345678901234567"))
                .isEqualTo("tiktok.com/t/ZSabc123");
    }
}
