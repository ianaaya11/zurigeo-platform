package com.zurigeo.enforcement.cases;

import static com.zurigeo.enforcement.cases.CaseStatus.ACTIONED;
import static com.zurigeo.enforcement.cases.CaseStatus.CLOSED;
import static com.zurigeo.enforcement.cases.CaseStatus.DISMISSED;
import static com.zurigeo.enforcement.cases.CaseStatus.REPORTED;
import static com.zurigeo.enforcement.cases.CaseStatus.VERIFIED;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class CaseStatusTest {

    @ParameterizedTest(name = "{0} -> {1} allowed={2}")
    @CsvSource({
            "REPORTED, VERIFIED, true",
            "REPORTED, DISMISSED, true",
            "REPORTED, ACTIONED, false",
            "REPORTED, CLOSED, false",
            "VERIFIED, ACTIONED, true",
            "VERIFIED, DISMISSED, true",
            "VERIFIED, REPORTED, false",
            "ACTIONED, CLOSED, true",
            "ACTIONED, DISMISSED, false",
            "CLOSED, REPORTED, false",
            "DISMISSED, VERIFIED, false",
    })
    void transitions(CaseStatus from, CaseStatus to, boolean allowed) {
        assertThat(from.canMoveTo(to)).isEqualTo(allowed);
    }

    @ParameterizedTest
    @EnumSource(CaseStatus.class)
    void noStatusMovesToItself(CaseStatus s) {
        assertThat(s.canMoveTo(s)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = CaseStatus.class, names = {"CLOSED", "DISMISSED"})
    void terminalStatusesAreTerminal(CaseStatus s) {
        assertThat(s.isTerminal()).isTrue();
    }

    @org.junit.jupiter.api.Test
    void happyPathReachesClosed() {
        assertThat(REPORTED.canMoveTo(VERIFIED) && VERIFIED.canMoveTo(ACTIONED) && ACTIONED.canMoveTo(CLOSED)).isTrue();
        assertThat(REPORTED.isTerminal() || DISMISSED.canMoveTo(REPORTED)).isFalse();
    }
}
