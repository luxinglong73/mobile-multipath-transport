package com.neu.acceleration.controller;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ExperimentMethodManagerTest {

    @After
    public void restoreDefault() {
        ExperimentMethodManager.set(ExperimentMethodManager.Method.LEGACY);
    }

    @Test
    public void legacyAndEtaCanBothBeSelected() {
        ExperimentMethodManager.set(ExperimentMethodManager.Method.LEGACY);
        assertEquals(ExperimentMethodManager.Method.LEGACY,
                ExperimentMethodManager.get());
        assertEquals("积压加权策略", ExperimentMethodManager.label(
                ExperimentMethodManager.Method.LEGACY));

        ExperimentMethodManager.set(ExperimentMethodManager.Method.ETA_WINDOW);
        assertEquals(ExperimentMethodManager.Method.ETA_WINDOW,
                ExperimentMethodManager.get());
        assertEquals("ETA 小窗口调度", ExperimentMethodManager.label(
                ExperimentMethodManager.Method.ETA_WINDOW));
    }

    @Test
    public void nullFallsBackToLegacy() {
        ExperimentMethodManager.set(null);
        assertEquals(ExperimentMethodManager.Method.LEGACY,
                ExperimentMethodManager.get());
    }
}
