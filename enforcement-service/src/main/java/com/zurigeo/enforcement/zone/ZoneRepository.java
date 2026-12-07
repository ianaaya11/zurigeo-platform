package com.zurigeo.enforcement.zone;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.zurigeo.enforcement.common.Domain;

public interface ZoneRepository extends JpaRepository<Zone, Long> {

    /** Zones of one domain whose boundary covers the point (GIST-indexed; boundary points count as inside). */
    @Query(value = """
            SELECT * FROM zones
            WHERE domain = :domain
              AND ST_Covers(geometry, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326))
            ORDER BY valid_from DESC
            """, nativeQuery = true)
    List<Zone> findCovering(@Param("domain") String domain, @Param("lat") double lat, @Param("lon") double lon);

    @Query("""
            SELECT z FROM Zone z
            WHERE (:domain IS NULL OR z.domain = :domain)
              AND (:type IS NULL OR z.type = :type)
            """)
    Page<Zone> search(@Param("domain") Domain domain, @Param("type") ZoneType type, Pageable pageable);

    boolean existsByCode(String code);
}
