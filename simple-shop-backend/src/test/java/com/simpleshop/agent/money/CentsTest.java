package com.simpleshop.agent.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CentsTest {

    @Test
    @DisplayName("元转分：整分精确，不产生浮点尾数")
    void convertsWholeCents() {
        assertThat(Cents.fromYuan(new BigDecimal("89.00"))).isEqualTo(8900);
        assertThat(Cents.fromYuan(new BigDecimal("0.01"))).isEqualTo(1);
        assertThat(Cents.fromYuan(new BigDecimal("999999.99"))).isEqualTo(99_999_999);
    }

    @Test
    @DisplayName("非整分直接抛错：宁可造数失败，也不要静默少一分")
    void rejectsFractionalCents() {
        assertThatThrownBy(() -> Cents.fromYuan(new BigDecimal("1.005")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("whole number of cents");
    }

    @Test
    @DisplayName("空值与负数拒绝")
    void rejectsNullAndNegative() {
        assertThatThrownBy(() -> Cents.fromYuan(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Cents.fromYuan(new BigDecimal("-1.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negative");
    }

    @Test
    @DisplayName("分转元保留两位小数")
    void convertsBackToYuan() {
        assertThat(Cents.toYuan(8900)).isEqualByComparingTo("89.00");
        assertThat(Cents.toYuan(1)).isEqualByComparingTo("0.01");
    }
}
