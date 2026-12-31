package com.portket.app.repository;

import com.portket.app.domain.InvestorProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface InvestorProfileRepository extends JpaRepository<InvestorProfile, Long> {

    Optional<InvestorProfile> findByUserId(Long userId);

    boolean existsByUserId(Long userId);
}
