package com.sellerdesk.expense.model;

import com.sellerdesk.common.model.AuditableDocument;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * One shop expense: ads, packaging, salary, ... (docs/modules/PROFIT.md §2).
 *
 * <p>Inserted once; edits and archive are conditional updates (version / not archived). Never
 * deleted: a wrong expense is archived, which takes it out of every total.
 *
 * <p>All indexes start with {@code shopId} (docs/SCHEMA.md §10). The two list indexes end with
 * {@code expenseDate, _id}, the list's sort, so MongoDB never sorts in memory.
 */
@Getter
@Setter
@NoArgsConstructor
@ToString
@Document("expenses")
@CompoundIndexes({
        @CompoundIndex(name = "shopId_archived_expenseDate_id",
                def = "{'shopId': 1, 'archived': 1, 'expenseDate': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_archived_category_expenseDate_id",
                def = "{'shopId': 1, 'archived': 1, 'category': 1, 'expenseDate': -1, '_id': -1}"),
        @CompoundIndex(name = "shopId_requestId", def = "{'shopId': 1, 'requestId': 1}", unique = true,
                partialFilter = "{'requestId': {'$exists': true}}")
})
public class Expense extends AuditableDocument {

    @Id
    private String id;

    @Field(targetType = FieldType.OBJECT_ID)
    private String shopId;

    private ExpenseCategory category;

    /** Poisha, {@code 1–1,000,000,000}. */
    private long amount;

    /** The Dhaka day it belongs to, stored as the instant of 00:00 Dhaka on that day. */
    private Instant expenseDate;

    private String note;

    /** Client UUID of the create (lowercase): a repeated create returns this expense. */
    private String requestId;

    private boolean archived;

    private Instant archivedAt;

    @Field(targetType = FieldType.OBJECT_ID)
    private String archivedBy;

    private String archivedByName;

    @Field(targetType = FieldType.OBJECT_ID)
    private String createdBy;

    private String createdByName;

    @Field(targetType = FieldType.OBJECT_ID)
    private String updatedBy;

    private String updatedByName;

    @Version
    private Long version;
}
