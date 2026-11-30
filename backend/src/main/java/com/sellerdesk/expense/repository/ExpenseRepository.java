package com.sellerdesk.expense.repository;

import com.sellerdesk.expense.model.Expense;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Single-expense reads. Every method takes the {@code shopId}. */
public interface ExpenseRepository extends MongoRepository<Expense, String> {

    Optional<Expense> findByIdAndShopId(String id, String shopId);

    Optional<Expense> findByShopIdAndRequestId(String shopId, String requestId);
}
