package com.ds.goroute.service.moderation;

import com.ds.goroute.type.ModerationCategory;
import com.ds.goroute.type.TakedownReason;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TakedownReasonTest {

    @Test
    void everyCategoryMapsToAStandardReason() {
        for (ModerationCategory category : ModerationCategory.values()) {
            assertThat(TakedownReason.fromCategory(category)).as(category.name()).isNotNull();
        }
        assertThat(TakedownReason.fromCategory(ModerationCategory.SCAM)).isEqualTo(TakedownReason.SPAM);
        assertThat(TakedownReason.fromCategory(ModerationCategory.HATE_SYMBOL)).isEqualTo(TakedownReason.HATE_HARASSMENT);
        assertThat(TakedownReason.fromCategory(null)).isEqualTo(TakedownReason.OTHER);
    }

    @Test
    void anOperatorsChoiceWinsOverTheCategory() {
        assertThat(TakedownReason.resolve(TakedownReason.COPYRIGHT, ModerationCategory.SPAM))
                .isEqualTo(TakedownReason.COPYRIGHT);
        assertThat(TakedownReason.resolve(null, ModerationCategory.SEXUAL)).isEqualTo(TakedownReason.OFFENSIVE);
    }

    @Test
    void snapshotsKeepOnlyWhatIsThere() {
        assertThat(TakedownSnapshot.of(" ", null, "")).isNull();
        assertThat(TakedownSnapshot.of("Hồ Gươm", "  đẹp ", null))
                .isEqualTo("{\"title\":\"Hồ Gươm\",\"text\":\"đẹp\"}");
        assertThat(TakedownSnapshot.of(null, "x".repeat(3000), null))
                .hasSize("{\"text\":\"\"}".length() + TakedownSnapshot.MAX_TEXT_LENGTH);
    }

    @Test
    void aFlagsContextBecomesASnapshot() {
        assertThat(TakedownSnapshot.fromFlagContext("{\"field\":\"title\",\"text\":\"Tên trip\"}"))
                .isEqualTo("{\"title\":\"Tên trip\"}");
        assertThat(TakedownSnapshot.fromFlagContext("{\"field\":\"image\",\"url\":\"https://x/y.webp\"}"))
                .isEqualTo("{\"imageUrl\":\"https://x/y.webp\"}");
        assertThat(TakedownSnapshot.fromFlagContext(null)).isNull();
    }
}
