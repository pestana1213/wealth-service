package com.finance.wealth_service.common;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceIdTests {

    @Test
    void aUuidNamesThatDevice() {
        UUID phone = UUID.fromString("01a2481a-e243-7682-9353-f0fc8f372c9d");

        assertThat(DeviceId.fromHeader("01a2481a-e243-7682-9353-f0fc8f372c9d")).isEqualTo(new DeviceId(phone));
        assertThat(DeviceId.fromHeader("01A2481A-E243-7682-9353-F0FC8F372C9D")).isEqualTo(new DeviceId(phone));
    }

    @Test
    void noHeaderNamesNoDevice() {
        assertThat(DeviceId.fromHeader(null)).isNull();
    }

    @Test
    void aValueThatIsNotAUuidNamesNoDevice() {
        assertThat(DeviceId.fromHeader("")).isNull();
        assertThat(DeviceId.fromHeader("my phone")).isNull();
        assertThat(DeviceId.fromHeader("01a2481a-e243-7682-9353-f0fc8f372c9z")).isNull();
        assertThat(DeviceId.fromHeader("1-1-1-1-1")).isNull();
    }
}
