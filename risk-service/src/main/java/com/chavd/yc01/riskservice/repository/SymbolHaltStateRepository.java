package com.chavd.yc01.riskservice.repository;

import com.chavd.yc01.riskservice.entity.SymbolHaltState;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SymbolHaltStateRepository extends JpaRepository<SymbolHaltState, UUID> {

    Optional<SymbolHaltState> findBySymbol(String symbol);
}
