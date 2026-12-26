package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import org.junit.Test;

/** The rail's and cards' shortened counts. */
public class CountsTest {
    @Test public void belowAThousandAsIs() {
        assertEquals("0", Counts.brief(0));
        assertEquals("7", Counts.brief(7));
        assertEquals("999", Counts.brief(999));
        assertEquals("0", Counts.brief(-3));
    }

    @Test public void thousands() {
        assertEquals("1K", Counts.brief(1000));
        assertEquals("1K", Counts.brief(1099));
        assertEquals("1.2K", Counts.brief(1250));
        assertEquals("9.9K", Counts.brief(9999));
        assertEquals("10K", Counts.brief(10_000));
        assertEquals("123K", Counts.brief(123_456));
        assertEquals("999K", Counts.brief(999_999));
    }

    @Test public void millionsAndBillions() {
        assertEquals("1M", Counts.brief(1_000_000));
        assertEquals("3.4M", Counts.brief(3_456_789));
        assertEquals("12M", Counts.brief(12_345_678));
        assertEquals("999M", Counts.brief(999_999_999));
        assertEquals("1.2B", Counts.brief(1_234_567_890L));
    }
}
