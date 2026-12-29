package com.deckpad.tablet;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HousePageTest {

    @Test
    public void formatsTheBill() {
        assertEquals("29 Dec", HousePage.formatDate("2026-12-29"));
        assertEquals("1 Jan", HousePage.formatDate("2027-01-01"));
        assertEquals("", HousePage.formatDate(""));
        assertEquals("\u20ac41.50", HousePage.formatEuros(41.5));
    }
}
