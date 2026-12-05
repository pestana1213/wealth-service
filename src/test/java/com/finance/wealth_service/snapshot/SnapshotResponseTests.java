package com.finance.wealth_service.snapshot;

import com.finance.wealth_service.snapshot.dto.SnapshotResponse.BucketItem;
import com.finance.wealth_service.snapshot.dto.SnapshotResponse.ValuationItem;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SnapshotResponseTests {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void amountsAreTextWithTheirCents() {
        BucketItem car = new BucketItem(UUID.randomUUID(), 3L, UUID.randomUUID(), "Car",
                new BigDecimal("1100.00"), false);

        JsonNode json = mapper.valueToTree(car);

        assertThat(json.get("currentAmount").isString()).isTrue();
        assertThat(json.get("currentAmount").asString()).isEqualTo("1100.00");
        assertThat(json.get("version").asLong()).isEqualTo(3L);
    }

    @Test
    void aMissingAmountStaysNull() {
        ValuationItem valuation = new ValuationItem(UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("1200.00"), null, LocalDate.of(2026, 12, 5));

        JsonNode json = mapper.valueToTree(valuation);

        assertThat(json.get("value").asString()).isEqualTo("1200.00");
        assertThat(json.get("investedMoney").isNull()).isTrue();
    }
}
