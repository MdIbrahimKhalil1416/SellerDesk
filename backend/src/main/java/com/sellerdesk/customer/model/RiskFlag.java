package com.sellerdesk.customer.model;

import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/**
 * Manual owner risk override embedded on {@link Customer} (docs/modules/RISK.md §4.1).
 * Absent on {@code customers} when cleared ({@link RiskFlagType#NONE}).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class RiskFlag {

    private RiskFlagType flag;

    private String reason;

    @Field(targetType = FieldType.OBJECT_ID)
    private String setBy;

    private String setByName;

    private Instant setAt;
}
