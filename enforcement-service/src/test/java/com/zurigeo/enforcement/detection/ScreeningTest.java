package com.zurigeo.enforcement.detection;

import static com.zurigeo.enforcement.support.Fixtures.DAY;
import static com.zurigeo.enforcement.support.Fixtures.active;
import static com.zurigeo.enforcement.support.Fixtures.ais;
import static com.zurigeo.enforcement.support.Fixtures.alongside;
import static com.zurigeo.enforcement.support.Fixtures.dark;
import static com.zurigeo.enforcement.support.Fixtures.encounter;
import static com.zurigeo.enforcement.support.Fixtures.loitering;
import static com.zurigeo.enforcement.support.Fixtures.mining;
import static com.zurigeo.enforcement.support.Fixtures.radarAlongside;
import static com.zurigeo.enforcement.support.Fixtures.radarLoitering;
import static com.zurigeo.enforcement.support.Fixtures.radarPair;
import static com.zurigeo.enforcement.support.Fixtures.radarTarget;
import static com.zurigeo.enforcement.support.Fixtures.unknownAis;
import static com.zurigeo.enforcement.support.Fixtures.vessel;
import static com.zurigeo.enforcement.support.Fixtures.zone;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.zurigeo.enforcement.alert.AlertType;
import com.zurigeo.enforcement.alert.Severity;
import com.zurigeo.enforcement.zone.Zone;
import com.zurigeo.enforcement.zone.ZoneStatus;
import com.zurigeo.enforcement.zone.ZoneType;
import com.zurigeo.events.VesselInfo;

class ScreeningTest {

    private final Screening screening = new Screening(ScreeningProperties.defaults());

    @Nested
    class Mining {

        @Test
        void lowConfidenceIsRecordedButNotAlerted() {
            Verdict v = screening.screen(mining("d1", 5.3, -2.0, 1.0, 0.2), List.of());
            assertThat(v.outcome()).isEqualTo(Outcome.LOW_CONFIDENCE);
            assertThat(v.raisesAlert()).isFalse();
        }

        @Test
        void insideLicenceInForceDuringWindowIsLicensed() {
            Zone licence = active("PL-1", ZoneType.MINING_LICENCE);
            Verdict v = screening.screen(mining("d1", 5.3, -2.0, 1.0, 0.9), List.of(licence));
            assertThat(v.outcome()).isEqualTo(Outcome.LICENSED);
            assertThat(v.zone()).isSameAs(licence);
        }

        @Test
        void licenceThatExpiredAfterTheImageryStillCovers() {
            // Expired today, but live during the imagery window: not a violation.
            Zone licence = zone("PL-1", ZoneType.MINING_LICENCE, ZoneStatus.EXPIRED, DAY.minusYears(3), DAY.minusDays(1));
            assertThat(screening.screen(mining("d1", 5.3, -2.0, 1.0, 0.9), List.of(licence)).outcome())
                    .isEqualTo(Outcome.LICENSED);
        }

        @Test
        void licenceExpiredBeforeTheWindowRaisesExpiredLicence() {
            Zone licence = zone("PL-1", ZoneType.MINING_LICENCE, ZoneStatus.EXPIRED, DAY.minusYears(3), DAY.minusMonths(2));
            Verdict v = screening.screen(mining("d1", 5.3, -2.0, 1.0, 0.9), List.of(licence));
            assertThat(v.alertType()).isEqualTo(AlertType.EXPIRED_LICENCE);
            assertThat(v.severity()).isEqualTo(Severity.MEDIUM);
            assertThat(v.message()).contains("PL-1");
        }

        @Test
        void suspendedLicenceDoesNotCover() {
            Zone licence = zone("PL-1", ZoneType.MINING_LICENCE, ZoneStatus.SUSPENDED, DAY.minusYears(3), null);
            assertThat(screening.screen(mining("d1", 5.3, -2.0, 1.0, 0.9), List.of(licence)).alertType())
                    .isEqualTo(AlertType.EXPIRED_LICENCE);
        }

        @Test
        void unlicensedSeverityDependsOnArea() {
            assertThat(screening.screen(mining("big", 5.3, -2.0, 0.20, 0.9), List.of()).severity())
                    .isEqualTo(Severity.HIGH);
            Verdict small = screening.screen(mining("small", 5.3, -2.0, 0.01, 0.9), List.of());
            assertThat(small.alertType()).isEqualTo(AlertType.UNLICENSED_MINING);
            assertThat(small.severity()).isEqualTo(Severity.MEDIUM);
        }

        @Test
        void fishingZonesDoNotLicenseMining() {
            Verdict v = screening.screen(mining("d1", 5.3, -2.0, 0.2, 0.9), List.of(active("GH-EEZ", ZoneType.EEZ)));
            assertThat(v.alertType()).isEqualTo(AlertType.UNLICENSED_MINING);
        }
    }

    @Nested
    class Fishing {

        private final Zone eez = active("GH-EEZ", ZoneType.EEZ);
        private final Zone iez = active("GH-IEZ", ZoneType.INSHORE_EXCLUSIVE_ZONE);
        private final Zone mpa = active("GH-MPA-1", ZoneType.MARINE_PROTECTED_AREA);

        @Test
        void outsideEveryZoneIsOutOfJurisdiction() {
            Verdict v = screening.screen(vessel("v1", 2.0, -1.0, dark(40)), List.of());
            assertThat(v.outcome()).isEqualTo(Outcome.OUTSIDE_JURISDICTION);
        }

        @Test
        void darkVesselInIezIsHigh() {
            Verdict v = screening.screen(vessel("v1", 5.0, -0.8, dark(42)), List.of(eez, iez));
            assertThat(v.alertType()).isEqualTo(AlertType.DARK_VESSEL_IEZ);
            assertThat(v.severity()).isEqualTo(Severity.HIGH);
            assertThat(v.zone()).isSameAs(iez);
            assertThat(v.message()).contains("no AIS match").contains("~42 m").contains("radar");
        }

        @Test
        void darkVesselInMpaIsHigh() {
            Verdict v = screening.screen(vessel("v1", 5.0, -0.8, dark(30)), List.of(eez, mpa));
            assertThat(v.alertType()).isEqualTo(AlertType.DARK_VESSEL_MPA);
            assertThat(v.severity()).isEqualTo(Severity.HIGH);
        }

        @Test
        void darkVesselElsewhereInEezIsMedium() {
            Verdict v = screening.screen(vessel("v1", 4.0, -1.0, dark(60)), List.of(eez));
            assertThat(v.alertType()).isEqualTo(AlertType.DARK_VESSEL_EEZ);
            assertThat(v.severity()).isEqualTo(Severity.MEDIUM);
        }

        @Test
        void aisVisibleLicensedVesselIsNotFlagged() {
            Verdict v = screening.screen(vessel("v1", 4.0, -1.0, ais("627000001", true)), List.of(eez));
            assertThat(v.outcome()).isEqualTo(Outcome.NOT_FLAGGED);
        }

        @Test
        void unknownLicenceIsNotTreatedAsUnlicensed() {
            Verdict v = screening.screen(vessel("v1", 4.0, -1.0, ais("627000001", null)), List.of(eez));
            assertThat(v.outcome()).isEqualTo(Outcome.NOT_FLAGGED);
        }

        @Test
        void aisVisibleUnlicensedVesselIsHigh() {
            Verdict v = screening.screen(vessel("v1", 4.0, -1.0, ais("627000001", false)), List.of(eez));
            assertThat(v.alertType()).isEqualTo(AlertType.UNLICENSED_VESSEL);
            assertThat(v.severity()).isEqualTo(Severity.HIGH);
            assertThat(v.message()).contains("627000001");
        }

        @Test
        void largeVesselWithUnknownAisInRestrictedZoneIsAMediumLead() {
            Verdict v = screening.screen(vessel("v1", 5.0, -0.8, unknownAis(45.0)), List.of(eez, iez));
            assertThat(v.alertType()).isEqualTo(AlertType.AIS_UNKNOWN_RESTRICTED);
            assertThat(v.severity()).isEqualTo(Severity.MEDIUM);
            assertThat(v.message()).contains("AIS status unknown").doesNotContain("no AIS match");
        }

        @Test
        void unknownAisIsNotFlaggedForSmallVesselsOrOpenEez() {
            assertThat(screening.screen(vessel("v1", 5.0, -0.8, unknownAis(12.0)), List.of(eez, iez)).outcome())
                    .isEqualTo(Outcome.NOT_FLAGGED);                         // canoe-sized: what the IEZ is for
            assertThat(screening.screen(vessel("v2", 5.0, -0.8, unknownAis(null)), List.of(eez, mpa)).outcome())
                    .isEqualTo(Outcome.NOT_FLAGGED);                         // no size estimate: too little evidence
            assertThat(screening.screen(vessel("v3", 4.0, -1.0, unknownAis(45.0)), List.of(eez)).outcome())
                    .isEqualTo(Outcome.NOT_FLAGGED);                         // open EEZ: no restriction applies
        }

        @Nested
        class Loitering {

            private final Zone port = active("GH-TEMA-ANCH", ZoneType.PORT_AREA);
            private static final int CARGO = 70;

            @Test
            void declaredCargoShipLoiteringInIezIsAMediumLeadThatShowsTheMismatch() {
                Verdict v = screening.screen(vessel("l1", 5.0, -0.8, loitering("636000777", CARGO, null, 150)),
                        List.of(eez, iez));
                assertThat(v.alertType()).isEqualTo(AlertType.LOITERING_RESTRICTED);
                assertThat(v.severity()).isEqualTo(Severity.MEDIUM);
                assertThat(v.message()).contains("declared cargo").contains("2.5 h").contains("GH-IEZ")
                        .contains("636000777");
            }

            @Test
            void knownFishingVesselsLoiteringInRestrictedZonesAreHigh() {
                // Declared fishing, or on the register: a licence for the EEZ does not cover the IEZ.
                assertThat(screening.screen(vessel("l1", 5.0, -0.8, loitering("1", 30, null, 150)),
                        List.of(eez, iez)).severity()).isEqualTo(Severity.HIGH);
                Verdict licensed = screening.screen(vessel("l2", 5.0, -0.8, loitering("2", null, true, 150)),
                        List.of(eez, mpa));
                assertThat(licensed.severity()).isEqualTo(Severity.HIGH);
                assertThat(licensed.message()).contains("licensed");
            }

            @Test
            void aDeclaredCargoShipThatZigZagsLikeATrawlerIsHigh() {
                Verdict v = screening.screen(vessel("l1", 5.0, -0.8,
                        loitering("636000777", CARGO, null, 150, "MANOEUVRING")), List.of(eez, iez));
                assertThat(v.severity()).isEqualTo(Severity.HIGH);
                assertThat(v.message()).contains("declared cargo").contains("zig-zagging or circling");
                Verdict holding = screening.screen(vessel("l2", 5.0, -0.8,
                        loitering("636000778", CARGO, null, 150, "STATIONARY")), List.of(eez, iez));
                assertThat(holding.severity()).isEqualTo(Severity.MEDIUM);
                assertThat(holding.message()).contains("holding position");
            }

            @Test
            void portAndAnchorageAreasSuppressLoitering() {
                Verdict v = screening.screen(vessel("l1", 5.0, -0.8, loitering("636000777", CARGO, null, 600)),
                        List.of(eez, iez, port));
                assertThat(v.outcome()).isEqualTo(Outcome.NOT_FLAGGED);
                assertThat(v.zone()).isSameAs(port);
            }

            @Test
            void loiteringInTheOpenEezIsNormalUnlessUnlicensed() {
                assertThat(screening.screen(vessel("l1", 4.0, -1.0, loitering("1", 30, true, 300)), List.of(eez))
                        .outcome()).isEqualTo(Outcome.NOT_FLAGGED);
                assertThat(screening.screen(vessel("l2", 4.0, -1.0, loitering("2", 30, false, 300)), List.of(eez))
                        .alertType()).isEqualTo(AlertType.UNLICENSED_VESSEL);
            }

            @Test
            void repeatLoiteringByOneVesselLandsOnOneAlertWhereverItHappens() {
                String a = screening.screen(vessel("l1", 5.0, -0.8, loitering("636000777", CARGO, null, 150)),
                        List.of(eez, iez)).alertKey();
                String b = screening.screen(vessel("l2", 5.25, -0.55, loitering("636000777", CARGO, null, 200)),
                        List.of(eez, iez)).alertKey();
                String other = screening.screen(vessel("l3", 5.0, -0.8, loitering("636000888", CARGO, null, 150)),
                        List.of(eez, iez)).alertKey();
                assertThat(a).isEqualTo(b).isNotEqualTo(other);
            }
        }

        @Nested
        class SmallCraft {

            private final Zone port = active("GH-TEMA-ANCH", ZoneType.PORT_AREA);

            @Test
            void aCanoeWithNoAisIsNotALeadInTheIezOrOpenEez() {
                for (var zones : List.of(List.of(eez, iez), List.of(eez))) {
                    Verdict v = screening.screen(vessel("s1", 5.0, -0.8, dark(9)), zones);
                    assertThat(v.outcome()).isEqualTo(Outcome.NOT_FLAGGED);
                    assertThat(v.message()).contains("canoes don't carry AIS");
                }
                // Larger hulls keep the old rule: 15 m is the boundary.
                assertThat(screening.screen(vessel("s2", 5.0, -0.8, dark(15)), List.of(eez, iez)).alertType())
                        .isEqualTo(AlertType.DARK_VESSEL_IEZ);
            }

            @Test
            void canoesStillCountInProtectedAreasAndClosedSeasons() {
                assertThat(screening.screen(vessel("s1", 5.0, -0.8, dark(9)), List.of(eez, iez, mpa)).alertType())
                        .isEqualTo(AlertType.DARK_VESSEL_MPA);
                Zone season = zone("CS-2026", ZoneType.CLOSED_SEASON, ZoneStatus.ACTIVE, DAY.minusDays(10),
                        DAY.plusDays(20));
                assertThat(screening.screen(vessel("s2", 5.0, -0.8, dark(9)), List.of(eez, iez, season)).alertType())
                        .isEqualTo(AlertType.CLOSED_SEASON_ACTIVITY);
            }

            @Test
            void canoesAlongsideAnUnlicensedTrawlerAreAHighSaikoLead() {
                Verdict v = screening.screen(vessel("a1", 4.3, -1.4, alongside("627000050", true, false, 3)),
                        List.of(eez));
                assertThat(v.alertType()).isEqualTo(AlertType.SAIKO_SUSPECTED);
                assertThat(v.severity()).isEqualTo(Severity.HIGH);
                assertThat(v.message()).contains("MMSI 627000050").contains("not on the licensed-vessel register")
                        .contains("3 small craft alongside").contains("saiko");
            }

            @Test
            void severityDependsOnWhatTheLargeVesselIs() {
                // Licensed trawlers may not tranship at sea either; a dark mother vessel is worse, not better.
                assertThat(screening.screen(vessel("a1", 4.3, -1.4, alongside("1", true, true, 2)), List.of(eez))
                        .severity()).isEqualTo(Severity.HIGH);
                assertThat(screening.screen(vessel("a2", 4.3, -1.4, alongside(null, false, null, 2)), List.of(eez))
                        .severity()).isEqualTo(Severity.HIGH);
                // AIS-visible but not known to fish (e.g. a cargo ship canoes come alongside to trade).
                assertThat(screening.screen(vessel("a3", 4.3, -1.4, alongside("636000001", true, null, 2)),
                        List.of(eez)).severity()).isEqualTo(Severity.MEDIUM);
            }

            @Test
            void inPortItIsNotFlaggedAndRepeatsByOneVesselLandOnOneAlert() {
                assertThat(screening.screen(vessel("a1", 5.0, -0.8, alongside("1", true, false, 2)),
                        List.of(eez, port)).outcome()).isEqualTo(Outcome.NOT_FLAGGED);
                String a = screening.screen(vessel("a2", 4.3, -1.4, alongside("1", true, false, 2)), List.of(eez))
                        .alertKey();
                String b = screening.screen(vessel("a3", 3.9, -2.4, alongside("1", true, false, 5)), List.of(eez))
                        .alertKey();
                assertThat(a).isEqualTo(b).endsWith("MMSI:1");
            }
        }

        @Nested
        class CoastalRadar {

            private static final int CARGO = 70;

            @Test
            void aLiveTargetWithoutAisFollowsTheDarkVesselRules() {
                Verdict inIez = screening.screen(vessel("r1", 5.05, -0.95, radarTarget("GH-TEMA/T-7", 40.0)),
                        List.of(eez, iez));
                assertThat(inIez.alertType()).isEqualTo(AlertType.DARK_VESSEL_IEZ);
                assertThat(inIez.message()).contains("tracked by coastal radar").contains("~40 m")
                        .contains("track GH-TEMA/T-7");
                assertThat(screening.screen(vessel("r2", 4.0, -1.0, radarTarget("GH-TEMA/T-8", null)), List.of(eez))
                        .alertType()).isEqualTo(AlertType.DARK_VESSEL_EEZ);
            }

            @Test
            void aCanoeWorkingTheIezIsNormalButALargeVesselWithoutAisLoiteringThereIsHigh() {
                assertThat(screening.screen(vessel("r1", 5.1, -0.8, radarLoitering("GH-TAK/T-55", 9.0, 150, "MANOEUVRING")),
                        List.of(eez, iez)).outcome()).isEqualTo(Outcome.NOT_FLAGGED);
                assertThat(screening.screen(vessel("r2", 5.1, -0.8, radarLoitering("GH-TAK/T-56", 9.0, 150, null)),
                        List.of(eez, iez, mpa)).alertType()).isEqualTo(AlertType.LOITERING_RESTRICTED);  // not in an MPA
                Verdict dark = screening.screen(vessel("r3", 5.1, -0.8,
                        radarLoitering("GH-TAK/T-60", 38.0, 150, "STATIONARY")), List.of(eez, iez));
                assertThat(dark.severity()).isEqualTo(Severity.HIGH);
                assertThat(dark.message()).contains("(no AIS)").contains("track GH-TAK/T-60");
                assertThat(dark.alertKey()).endsWith("TRACK:GH-TAK/T-60");
            }

            @Test
            void aCanoeAlongsideAFishingVesselForHoursIsSaikoOnTheTrawlersAlert() {
                Verdict v = screening.screen(vessel("r1", 4.5, -1.7,
                        radarAlongside("627000070", 30, false, "GH-TAK/T-118", 9.0, 145)), List.of(eez));
                assertThat(v.alertType()).isEqualTo(AlertType.SAIKO_SUSPECTED);
                assertThat(v.severity()).isEqualTo(Severity.HIGH);
                assertThat(v.message()).contains("MMSI 627000070 (declared fishing, not licensed)")
                        .contains("radar track GH-TAK/T-118 (~9 m, no AIS)").contains("saiko");
                // Same alert as saiko seen in a satellite image of the same trawler.
                Verdict fromImage = screening.screen(vessel("s1", 4.5, -1.7,
                        alongside("627000070", true, false, 2)), List.of(eez));
                assertThat(v.alertKey()).isEqualTo(fromImage.alertKey());
            }

            @Test
            void aLargerVesselWithoutAisMeetingAnotherIsATransshipmentLead() {
                Verdict withTrawler = screening.screen(vessel("r1", 4.5, -1.7,
                        radarAlongside("627000070", 30, null, "GH-TAK/T-200", 60.0, 150)), List.of(eez));
                assertThat(withTrawler.alertType()).isEqualTo(AlertType.ENCOUNTER_AT_SEA);
                assertThat(withTrawler.severity()).isEqualTo(Severity.HIGH);
                assertThat(withTrawler.message()).contains("with a vessel showing no AIS");
                Verdict withCargo = screening.screen(vessel("r2", 4.5, -1.7,
                        radarAlongside("636000001", CARGO, null, "GH-TAK/T-201", null, 150)), List.of(eez));
                assertThat(withCargo.severity()).isEqualTo(Severity.MEDIUM);           // still flagged: no AIS
            }

            @Test
            void canoesTogetherOrTradingWithACargoShipInTheOpenEezAreNotLeads() {
                assertThat(screening.screen(vessel("r1", 4.5, -1.7,
                        radarPair("GH-TAK/T-1", 9.0, "GH-TAK/T-2", 10.0)), List.of(eez, iez)).outcome())
                        .isEqualTo(Outcome.NOT_FLAGGED);
                assertThat(screening.screen(vessel("r2", 4.5, -1.7,
                        radarAlongside("636000001", CARGO, null, "GH-TAK/T-3", 9.0, 150)), List.of(eez)).outcome())
                        .isEqualTo(Outcome.NOT_FLAGGED);
                assertThat(screening.screen(vessel("r3", 4.5, -1.7,
                        radarPair("GH-TAK/T-4", 9.0, "GH-TAK/T-5", 45.0)), List.of(eez)).severity())
                        .isEqualTo(Severity.MEDIUM);
            }
        }

        @Nested
        class Encounters {

            private final Zone port = active("GH-TEMA-ANCH", ZoneType.PORT_AREA);
            private static final int CARGO = 70;
            private static final int TANKER = 80;

            @Test
            void aFishingVesselMeetingACarrierAnywhereInTheEezIsHigh() {
                Verdict v = screening.screen(vessel("e1", 4.0, -1.5,
                        encounter("627000500", 30, false, "636000500", CARGO, 150)), List.of(eez));
                assertThat(v.alertType()).isEqualTo(AlertType.ENCOUNTER_AT_SEA);
                assertThat(v.severity()).isEqualTo(Severity.HIGH);
                assertThat(v.message()).contains("627000500").contains("declared fishing").contains("not licensed")
                        .contains("636000500").contains("declared cargo").contains("2.5 h")
                        .contains("possible at-sea transshipment");
            }

            @Test
            void twoNonFishingShipsMeetInTheOpenEezWithoutAnAlertButInTheIezItIsMedium() {
                VesselInfo bunkering = encounter("636000600", CARGO, null, "636000601", TANKER, 180);
                assertThat(screening.screen(vessel("e1", 4.0, -1.5, bunkering), List.of(eez)).outcome())
                        .isEqualTo(Outcome.NOT_FLAGGED);
                Verdict inIez = screening.screen(vessel("e2", 5.0, -0.8, bunkering), List.of(eez, iez));
                assertThat(inIez.alertType()).isEqualTo(AlertType.ENCOUNTER_AT_SEA);
                assertThat(inIez.severity()).isEqualTo(Severity.MEDIUM);
                assertThat(inIez.zone()).isSameAs(iez);
            }

            @Test
            void meetingsInPortOrOutsideJurisdictionAreNotAlerted() {
                VesselInfo e = encounter("627000500", 30, null, "636000500", CARGO, 150);
                assertThat(screening.screen(vessel("e1", 5.0, -0.8, e), List.of(eez, iez, port)).outcome())
                        .isEqualTo(Outcome.NOT_FLAGGED);
                assertThat(screening.screen(vessel("e2", 2.0, -1.0, e), List.of()).outcome())
                        .isEqualTo(Outcome.OUTSIDE_JURISDICTION);
            }

            @Test
            void anEncounterIsNotAlsoScreenedAsLoitering() {
                Verdict v = screening.screen(vessel("e1", 5.0, -0.8,
                        encounter("627000500", 30, true, "636000500", CARGO, 150)), List.of(eez, iez));
                assertThat(v.alertType()).isEqualTo(AlertType.ENCOUNTER_AT_SEA);
            }

            @Test
            void repeatMeetingsOfOnePairLandOnOneAlertWhicheverVesselIsPrimary() {
                String a = screening.screen(vessel("e1", 4.0, -1.5,
                        encounter("627000500", 30, null, "636000500", CARGO, 150)), List.of(eez)).alertKey();
                String b = screening.screen(vessel("e2", 4.3, -1.1,
                        encounter("636000500", CARGO, null, "627000500", 30, 200)), List.of(eez)).alertKey();
                String other = screening.screen(vessel("e3", 4.0, -1.5,
                        encounter("627000500", 30, null, "636000999", CARGO, 150)), List.of(eez)).alertKey();
                assertThat(a).isEqualTo(b).isNotEqualTo(other);
            }
        }

        @Test
        void closedSeasonOnlyAppliesInsideItsDates() {
            Zone season = zone("CS-2026", ZoneType.CLOSED_SEASON, ZoneStatus.ACTIVE, DAY.minusDays(10), DAY.plusDays(20));
            Zone pastSeason = zone("CS-2025", ZoneType.CLOSED_SEASON, ZoneStatus.ACTIVE,
                    DAY.minusYears(1), DAY.minusYears(1).plusMonths(1));

            Verdict during = screening.screen(vessel("v1", 4.0, -1.0, ais("627000001", true)), List.of(eez, season));
            assertThat(during.alertType()).isEqualTo(AlertType.CLOSED_SEASON_ACTIVITY);
            assertThat(during.severity()).isEqualTo(Severity.HIGH);

            Verdict after = screening.screen(vessel("v2", 4.0, -1.0, ais("627000001", true)), List.of(eez, pastSeason));
            assertThat(after.outcome()).isEqualTo(Outcome.NOT_FLAGGED);
        }

        @Test
        void iezTakesPriorityOverClosedSeasonForDarkVessels() {
            Zone season = zone("CS-2026", ZoneType.CLOSED_SEASON, ZoneStatus.ACTIVE, DAY.minusDays(10), DAY.plusDays(20));
            Verdict v = screening.screen(vessel("v1", 5.0, -0.8, dark(42)), List.of(eez, season, iez));
            assertThat(v.alertType()).isEqualTo(AlertType.DARK_VESSEL_IEZ);
        }

        @Test
        void fishingDetectionWithoutVesselEvidenceIsRejected() {
            assertThatThrownBy(() -> screening.screen(vessel("v1", 4.0, -1.0, null), List.of(eez)))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void alertsNeverCallAVesselIllegal() {
            for (var v : List.of(dark(40), ais("1", false), unknownAis(40.0), loitering("1", 70, null, 150),
                    loitering("1", 70, null, 150, "MANOEUVRING"), encounter("1", 30, false, "2", 70, 150),
                    alongside("1", true, false, 2), alongside(null, false, null, 2), dark(9),
                    radarTarget("S/T", 40.0), radarLoitering("S/T", 38.0, 150, null),
                    radarAlongside("1", 30, false, "S/T", 9.0, 150), radarPair("S/1", 9.0, "S/2", 45.0))) {
                for (var zones : List.of(List.of(eez), List.of(eez, iez), List.of(eez, mpa))) {
                    String msg = screening.screen(vessel("v", 5.0, -0.8, v), zones).message();
                    assertThat(msg.toLowerCase()).doesNotContain("illegal");
                }
            }
        }
    }

    @Nested
    class AlertKeys {

        @Test
        void sameCellSameKeyDifferentCellDifferentKey() {
            String a = screening.alertKey(AlertType.UNLICENSED_MINING, 5.3001, -2.0001);
            String b = screening.alertKey(AlertType.UNLICENSED_MINING, 5.3049, -2.0049);
            String c = screening.alertKey(AlertType.UNLICENSED_MINING, 5.3201, -2.0001);
            assertThat(a).isEqualTo(b).isNotEqualTo(c);
        }

        @Test
        void typeAndDomainArePartOfTheKey() {
            assertThat(screening.alertKey(AlertType.UNLICENSED_MINING, 5.3, -2.0))
                    .isNotEqualTo(screening.alertKey(AlertType.EXPIRED_LICENCE, 5.3, -2.0))
                    .startsWith("MINING:");
        }

        @Test
        void cellsAreStableAcrossZero() {
            // Truncation would merge -0.004 and +0.004 into cell 0; floor keeps them apart.
            assertThat(screening.alertKey(AlertType.DARK_VESSEL_EEZ, 4.0, -0.004))
                    .isNotEqualTo(screening.alertKey(AlertType.DARK_VESSEL_EEZ, 4.0, 0.004));
        }
    }
}
