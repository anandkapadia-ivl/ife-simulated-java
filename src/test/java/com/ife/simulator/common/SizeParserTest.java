package com.ife.simulator.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SizeParserTest {

    @ParameterizedTest
    @CsvSource({
            "500MB, 500000000",
            "1GB, 1000000000",
            "1.5GB, 1500000000",
            "2GB, 2000000000",
            "768MiB, 805306368",
            "1KiB, 1024",
            "1GiB, 1073741824",
            "100KB, 100000",
    })
    void parsesDecimalAndBinaryUnits(String input, long expectedBytes) {
        assertEquals(expectedBytes, SizeParser.parseToBytes(input));
    }

    @Test
    void acceptsValueExactlyEqualToTwoGigabytes() {
        assertEquals(2_000_000_000L, SizeParser.parseToBytes("2GB"));
        assertEquals(2147483648L, SizeParser.parseToBytes("2GiB"));
    }

    @Test
    void rejectsZeroValue() {
        assertThrows(IllegalArgumentException.class, () -> SizeParser.parseToBytes("0MB"));
    }

    @Test
    void rejectsNegativeValue() {
        assertThrows(IllegalArgumentException.class, () -> SizeParser.parseToBytes("-500MB"));
    }

    @Test
    void rejectsMalformedValue() {
        assertThrows(IllegalArgumentException.class, () -> SizeParser.parseToBytes("not-a-size"));
    }

    @Test
    void rejectsUnsupportedUnit() {
        assertThrows(IllegalArgumentException.class, () -> SizeParser.parseToBytes("500TB"));
    }

    @Test
    void rejectsBlankValue() {
        assertThrows(IllegalArgumentException.class, () -> SizeParser.parseToBytes(""));
        assertThrows(IllegalArgumentException.class, () -> SizeParser.parseToBytes(null));
    }

    @Test
    void decimalAndBinaryGigabyteAreDifferentByteCounts() {
        long decimal = SizeParser.parseToBytes("1GB");
        long binary = SizeParser.parseToBytes("1GiB");
        assertEquals(1_000_000_000L, decimal);
        assertEquals(1_073_741_824L, binary);
    }
}
