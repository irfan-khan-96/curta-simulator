package curta.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CurtaMachineTest {

    private static void turns(CurtaMachine m, int n) {
        for (int i = 0; i < n; i++) {
            m.turn();
        }
    }

    @Test
    void additiveTurnAddsSettingAndCountsOne() {
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(1234);
        turns(m, 3);
        assertEquals(3702, m.getResult());
        assertEquals(3, m.getCounter());
    }

    @Test
    void continuousTensCarryThroughWholeRegisters() {
        // Manual test: 1 in the units, one subtractive turn -> all nines, one additive turn -> all zeros.
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(1);
        m.setCrankPulled(true);
        m.turn();
        assertEquals("999999999999999", Registers.digits(m.getResult(), 15));
        assertEquals("99999999", Registers.digits(m.getCounter(), 8));
        m.setCrankPulled(false);
        m.turn();
        assertEquals(0, m.getResult());
        assertEquals(0, m.getCounter());
    }

    @Test
    void negativeResultShowsAsComplement() {
        // 34 - 81 = -47, shown as 10^15 - 47
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(34);
        m.turn();
        m.setSettingValue(81);
        m.setCrankPulled(true);
        m.turn();
        assertEquals(CurtaMachine.RESULT_MODULUS - 47, m.getResult());
        assertTrue(Registers.looksNegative(m.getResult(), CurtaMachine.RESULT_MODULUS));
        assertEquals("\u221247", Registers.negativeReading(m.getResult(), CurtaMachine.RESULT_MODULUS, 0));
    }

    @Test
    void multiplicationWithCarriageShifts() {
        // 8549.2 x 0.03204 = 273.916368
        CurtaMachine m = new CurtaMachine();
        NumberEntry.Parsed p = NumberEntry.parse("8549.2");
        m.setSettingValue(p.value());
        m.setSettingDecimals(p.decimals());
        m.setCarriagePosition(1);
        turns(m, 4);
        m.setCarriagePosition(3);
        turns(m, 2);
        m.setCarriagePosition(4);
        turns(m, 3);
        assertEquals(3204, m.getCounter());
        m.setResultDecimals(1 + 5);
        m.setCounterDecimals(5);
        assertEquals("273.916368", Registers.reading(m.getResult(), m.getResultDecimals()));
        assertEquals("0.03204", Registers.reading(m.getCounter(), m.getCounterDecimals()));
    }

    @Test
    void shortCutMultiplicationByNine() {
        // 13974 x 9 = 13974 x 10 - 13974 : one subtractive turn at pos 1, one additive at pos 2
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(13974);
        m.setCrankPulled(true);
        m.turn();
        m.setCrankPulled(false);
        m.setCarriagePosition(2);
        m.turn();
        assertEquals(125766, m.getResult());
        assertEquals(9, m.getCounter());
    }

    @Test
    void subtractiveDivisionWithReversingLever() {
        // 729 / 32.4 = 22.5
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(729);
        m.setCarriagePosition(8);
        m.turn();
        m.clearCounter();
        m.clearSetting();
        m.setSettingValue(324);
        m.setCounterReversed(true);
        m.setCrankPulled(true);
        turns(m, 2);
        m.setCarriagePosition(7);
        turns(m, 2);
        m.setCarriagePosition(6);
        turns(m, 5);
        assertEquals(0, m.getResult());
        assertEquals(22_500_000, m.getCounter());
        assertEquals("22.500000", Registers.reading(m.getCounter(), 7 - 1));
    }

    @Test
    void overshootIsRestoredByOneAdditiveTurn() {
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(7);
        m.turn();                        // result 7
        m.clearCounter();
        m.setSettingValue(3);
        m.setCounterReversed(true);
        m.setCrankPulled(true);
        turns(m, 3);                     // 7 - 9 -> complement, counter 3
        assertTrue(Registers.looksNegative(m.getResult(), CurtaMachine.RESULT_MODULUS));
        m.setCrankPulled(false);
        m.turn();                        // restore: counter back to 2
        assertEquals(1, m.getResult());     // 7 = 2 x 3 + 1
        assertEquals(2, m.getCounter());    // quotient 2
    }

    @Test
    void overflowBeyondFifteenPlacesIsLost() {
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(99_999_999_999L);
        m.setCarriagePosition(8);
        m.turn();
        // 99 999 999 999 x 10^7 keeps only the low 15 digits
        assertEquals(99_999_999_999L * 10_000_000L % CurtaMachine.RESULT_MODULUS, m.getResult());
        assertEquals(10_000_000, m.getCounter());
    }

    @Test
    void counterWrapsModuloTenToTheEight() {
        CurtaMachine m = new CurtaMachine();
        m.setCarriagePosition(8);
        turns(m, 10);
        assertEquals(0, m.getCounter());
    }

    @Test
    void clearsAndUndo() {
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(5);
        turns(m, 2);
        m.clearResult();
        assertEquals(0, m.getResult());
        assertEquals(2, m.getCounter());
        m.undo();
        assertEquals(10, m.getResult());
        m.clearAll();
        assertEquals(0, m.getResult());
        assertEquals(0, m.getCounter());
        m.undo();
        m.undo();
        m.undo();
        m.undo();
        assertEquals(0, m.getResult());
        assertFalse(m.canUndo());
        assertNull(m.undo());
    }

    @Test
    void clearingLeverSweepsWheelByWheel() {
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(4321);
        m.setCarriagePosition(3);
        m.turn();                                   // result 432 100, counter 100
        m.beginClearSweep();
        assertEquals(1, m.sweepResultPlace(3));
        assertEquals(432_000, m.getResult());
        for (int p = 4; p <= CurtaMachine.RESULT_DIGITS; p++) {
            m.sweepResultPlace(p);
        }
        m.endClearSweep();
        assertEquals(0, m.getResult());
        assertEquals(100, m.getCounter());
        assertEquals(JournalEntry.Kind.CLEAR_RESULT, m.getJournal().get(1).kind());
        m.undo();
        assertEquals(432_100, m.getResult());

        m.beginClearSweep();                         // lever moved but crossed no wheel
        m.endClearSweep();
        assertEquals(1, m.getJournal().size());      // journal unchanged: only the turn
        m.undo();
        assertEquals(0, m.getResult());              // undo goes back to before the turn
    }

    @Test
    void wheelMotionSeparatesDirectStepsFromRipplingCarries() {
        // 999 + 1: only the units wheel steps directly; the carry then ripples into places 2 and 3
        WheelMotion add = WheelMotion.of(999, 1000, 15, CurtaMachine.RESULT_MODULUS, 1);
        assertEquals(1, add.directSteps(1));
        assertFalse(add.hasCarry(1));
        assertTrue(add.hasCarry(2));
        assertTrue(add.hasCarry(3));
        assertTrue(add.hasCarry(4));
        assertFalse(add.hasCarry(5));
        assertEquals(3, add.carries());
        // at rest before and after the turn the wheels show the register digits
        for (int p = 1; p <= 4; p++) {
            assertEquals((999 / (long) Math.pow(10, p - 1)) % 10, Math.floorMod(Math.round(add.value(p, 0)), 10L));
            assertEquals((1000 / (long) Math.pow(10, p - 1)) % 10, Math.floorMod(Math.round(add.value(p, 1)), 10L));
        }
        // carries arrive one after another, lowest place first
        assertTrue(WheelMotion.carryStart(2) < WheelMotion.carryStart(3));

        // subtraction borrows the same way: 1000 - 1 = 999
        WheelMotion sub = WheelMotion.of(1000, 999, 15, CurtaMachine.RESULT_MODULUS, -1);
        assertEquals(3, sub.carries());
        assertEquals(9, Math.floorMod(Math.round(sub.value(3, 1)), 10L));

        // a real turn of the machine: 4 799 + 5 201 = 10 000
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(4799);
        m.turn();
        m.setSettingValue(5201);
        Change c = m.turn();
        WheelMotion t = WheelMotion.of(c.resultBefore(), c.resultAfter(), 15, CurtaMachine.RESULT_MODULUS, 1);
        for (int p = 1; p <= 15; p++) {
            long q = (long) Math.pow(10, p - 1);
            assertEquals(c.resultAfter() / q % 10, Math.floorMod(Math.round(t.value(p, 1)), 10L));
        }
    }

    @Test
    void journalMergesIdenticalTurns() {
        CurtaMachine m = new CurtaMachine();
        m.setSettingValue(42);
        turns(m, 4);
        m.setCarriagePosition(2);
        turns(m, 1);
        assertEquals(2, m.getJournal().size());
        assertEquals(4, m.getJournal().get(0).turns());
        m.undo();
        assertEquals(1, m.getJournal().size());
        m.undo();
        assertEquals(3, m.getJournal().get(0).turns());
    }

    @Test
    void numberEntryParsing() {
        assertEquals(new NumberEntry.Parsed(3204, 5), NumberEntry.parse("0.03204"));
        assertEquals(new NumberEntry.Parsed(12345678901L, 0), NumberEntry.parse("12 345 678 901"));
        assertEquals(new NumberEntry.Parsed(0, 0), NumberEntry.parse("000"));
        assertEquals(new NumberEntry.Parsed(25, 1), NumberEntry.parse("2,5"));
        assertThrows(IllegalArgumentException.class, () -> NumberEntry.parse("123456789012"));
        assertThrows(IllegalArgumentException.class, () -> NumberEntry.parse("-3"));
        assertThrows(IllegalArgumentException.class, () -> NumberEntry.parse("1.2.3"));
        assertThrows(IllegalArgumentException.class, () -> NumberEntry.parse("abc"));
    }

    @Test
    void machineFormatting() {
        assertEquals("000\u2009000\u2009273.916\u2009368", Registers.machine(273916368L, 15, 6));
        assertEquals(8, Registers.insignificantPrefix(273916368L, 15, 6));
        assertEquals("0.5", Registers.reading(5, 1));
        assertEquals("1\u2009234\u2009567", Registers.reading(1234567, 0));
    }
}
