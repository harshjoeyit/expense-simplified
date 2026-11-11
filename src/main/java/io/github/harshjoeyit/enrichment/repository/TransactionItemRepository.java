package io.github.harshjoeyit.enrichment.repository;

import io.github.harshjoeyit.enrichment.model.TransactionItem;

import java.util.*;

public interface TransactionItemRepository {

    TransactionItem save(TransactionItem item);

    List<TransactionItem> saveAll(List<TransactionItem> items);

    Optional<TransactionItem> findById(Long id);

    List<TransactionItem> findByTransactionId(Long transactionId);

    Map<Long, List<TransactionItem>> findByTransactionIds(Collection<Long> transactionIds);

    void deleteByTransactionId(Long transactionId);
}
