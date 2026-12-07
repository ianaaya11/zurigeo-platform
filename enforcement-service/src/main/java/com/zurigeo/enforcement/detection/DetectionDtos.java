package com.zurigeo.enforcement.detection;

import java.time.Instant;
import java.time.LocalDate;

import com.zurigeo.enforcement.common.Domain;

public final class DetectionDtos {

    private DetectionDtos() {}

    public record DetectionView(long id, String detectionId, String sweepId, Domain domain, Instant detectedAt,
                                LocalDate imageryStart, LocalDate imageryEnd, double lat, double lon,
                                double areaKm2, String region, String district, String kind, double confidence,
                                String mmsi, Boolean aisMatched, Double vesselLengthM, Boolean vesselLicensed,
                                String vesselSource, Integer shipType, Double speedKnots, Integer loiterMinutes,
                                String trackPattern, String partnerMmsi, Integer partnerShipType,
                                Integer smallCraftAlongside, String trackId, String partnerTrackId,
                                Double partnerLengthM,
                                Outcome outcome, String zoneCode, Long alertId) {

        public static DetectionView of(Detection d) {
            return new DetectionView(d.getId(), d.getDetectionId(), d.getSweepId(), d.getDomain(), d.getDetectedAt(),
                    d.getImageryStart(), d.getImageryEnd(), d.getLat(), d.getLon(), d.getAreaKm2(), d.getRegion(),
                    d.getDistrict(), d.getKind(), d.getConfidence(), d.getMmsi(), d.getAisMatched(),
                    d.getVesselLengthM(), d.getVesselLicensed(), d.getVesselSource(), d.getShipType(),
                    d.getSpeedKnots(), d.getLoiterMinutes(), d.getTrackPattern(), d.getPartnerMmsi(),
                    d.getPartnerShipType(), d.getSmallCraftAlongside(), d.getTrackId(),
                    d.getPartnerTrackId(), d.getPartnerLengthM(), d.getOutcome(),
                    d.getZone() == null ? null : d.getZone().getCode(),
                    d.getAlert() == null ? null : d.getAlert().getId());
        }
    }
}
