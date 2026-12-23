package com.example.paymentgateway.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    @Query("""
            select coalesce(sum(e.amount), 0) from LedgerEntry e
            where e.merchantId = :merchantId and e.account = :account and e.direction = :direction""")
    long sumForAccount(@Param("merchantId") UUID merchantId,
                       @Param("account") LedgerAccount account,
                       @Param("direction") EntryDirection direction);

    @Query("""
            select coalesce(sum(e.amount), 0) from LedgerEntry e
            where e.merchantId = :merchantId and e.direction = :direction""")
    long sumForMerchant(@Param("merchantId") UUID merchantId, @Param("direction") EntryDirection direction);
}
