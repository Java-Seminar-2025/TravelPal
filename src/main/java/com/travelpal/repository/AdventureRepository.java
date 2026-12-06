package com.travelpal.repository;

import com.travelpal.entity.Adventure;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdventureRepository extends JpaRepository<Adventure, UUID> {

    /** The user's current (latest) adventure on a plan, if they have started one. */
    Optional<Adventure> findFirstByUserIdAndPlanIdOrderByStartedAtDesc(UUID userId, UUID planId);

    List<Adventure> findByUserIdAndPlanId(UUID userId, UUID planId);
}
