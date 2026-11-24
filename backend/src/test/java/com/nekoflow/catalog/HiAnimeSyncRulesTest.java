package com.nekoflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HiAnimeSyncRulesTest {

    @Test
    void wholeSeriesBoundToOneEpisodeSpecialIsQuarantined() {
        assertThat(HiAnimeSyncService.exceedsOfficialCount(1, 1180)).isTrue();
        assertThat(HiAnimeSyncService.exceedsOfficialCount(10, 366)).isTrue();
    }

    @Test
    void smallDriftAroundTheOfficialTotalIsAccepted() {
        assertThat(HiAnimeSyncService.exceedsOfficialCount(1, 3)).isFalse();
        assertThat(HiAnimeSyncService.exceedsOfficialCount(12, 12)).isFalse();
        assertThat(HiAnimeSyncService.exceedsOfficialCount(12, 18)).isFalse();
        assertThat(HiAnimeSyncService.exceedsOfficialCount(12, 19)).isTrue();
    }

    @Test
    void unknownOfficialTotalNeverBlocks() {
        assertThat(HiAnimeSyncService.exceedsOfficialCount(null, 1180)).isFalse();
        assertThat(HiAnimeSyncService.exceedsOfficialCount(0, 1180)).isFalse();
    }
}
