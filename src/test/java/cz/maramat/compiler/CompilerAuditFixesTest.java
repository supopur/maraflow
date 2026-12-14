package cz.maramat.compiler;

import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockInstance;
import cz.maramat.model.DataType;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.Page;
import cz.maramat.model.Project;
import cz.maramat.model.StVariable;
import cz.maramat.model.Wire;
import cz.maramat.vm.NativeMaraVm;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CompilerAuditFixesTest {

    private static Project stProject(String code, StVariable... vars) {
        Project p = new Project();
        p.getPages().clear();
        p.getSymbolicTags().clear();
        Page st = new Page("Main", IecLanguage.ST);
        st.setStThreadId(2);
        for (StVariable v : vars) st.getStVariables().add(v);
        st.setStCode(code);
        p.getPages().add(st);
        return p;
    }

    @Test
    void stSuffixFbAndOutputAssign() {
        Project p = stProject("""
                Pump_TON(IN := TRUE, PT := 10, Q => DO4);
                """);
        var prog = BytecodeCompiler.compileProgram(p);
        try (NativeMaraVm vm = new NativeMaraVm()) {
            assertEquals(0, vm.loadImage(prog.image()));
            assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
            vm.stepThread(2, 20_000);
            assertTrue(vm.getVirtualDo(4), "Pump_TON with Q => DO4 must drive DO4");
        }
    }

    @Test
    void declaredIoPrefixVariablesAreNotHardwareIo() {
        Project p = stProject("""
                DIFF := 42;
                AIR_TEMP := 10.5;
                DO0 := (DIFF = 42) AND (AIR_TEMP > 10.0);
                """,
                new StVariable(StVariable.Scope.VAR, "DIFF", DataType.INT, "0", ""),
                new StVariable(StVariable.Scope.VAR, "AIR_TEMP", DataType.FLOAT, "0.0", ""));
        var prog = BytecodeCompiler.compileProgram(p);
        try (NativeMaraVm vm = new NativeMaraVm()) {
            assertEquals(0, vm.loadImage(prog.image()));
            assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
            vm.stepThread(2, 20_000);
            assertTrue(vm.getVirtualDo(0), "Declared DIFF and AIR_TEMP must not be overwritten by DI0/AI0");
        }
    }

    @Test
    void stCaseListsRangesNegativeAndFullStatements() {
        Project p = stProject("""
                CASE Mode OF
                    -1: DO0 := TRUE;
                    1, 2: DO1 := TRUE;
                    3..5:
                        FOR i := 3 TO 1 BY -1 DO
                            sum := sum + i;
                        END_FOR;
                        DO2 := (sum = 6);
                END_CASE;
                """,
                new StVariable(StVariable.Scope.VAR, "Mode", DataType.INT, "0", ""),
                new StVariable(StVariable.Scope.VAR, "i", DataType.INT, "0", ""),
                new StVariable(StVariable.Scope.VAR, "sum", DataType.INT, "0", ""));

        for (int mode : new int[]{-1, 2, 4}) {
            p.getPages().getFirst().getStVariables().getFirst().setInitialValue(Integer.toString(mode));
            var prog = BytecodeCompiler.compileProgram(p);
            try (NativeMaraVm vm = new NativeMaraVm()) {
                assertEquals(0, vm.loadImage(prog.image()));
                assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
                vm.stepThread(2, 20_000);
                assertEquals(mode == -1, vm.getVirtualDo(0), "mode=" + mode);
                assertEquals(mode == 2, vm.getVirtualDo(1), "mode=" + mode);
                assertEquals(mode == 4, vm.getVirtualDo(2), "mode=" + mode);
            }
        }
    }

    @Test
    void stHexAndUnderscoreLiteralsAndRoundAndLong() {
        Project p = stProject("""
                mask := 16#FF;
                big := 1_000;
                r1 := ROUND(2.7);
                r2 := ROUND(-2.7);
                lval := 2_000_000_000;
                lval := lval + 2_000_000_000;
                DO0 := (mask = 255) AND (big = 1000) AND (r1 = 3) AND (r2 = -3) AND (lval > 3_000_000_000);
                """,
                new StVariable(StVariable.Scope.VAR, "mask", DataType.INT, "0", ""),
                new StVariable(StVariable.Scope.VAR, "big", DataType.INT, "0", ""),
                new StVariable(StVariable.Scope.VAR, "r1", DataType.INT, "0", ""),
                new StVariable(StVariable.Scope.VAR, "r2", DataType.INT, "0", ""),
                new StVariable(StVariable.Scope.VAR, "lval", DataType.LONG, "0", ""));
        var prog = BytecodeCompiler.compileProgram(p);
        try (NativeMaraVm vm = new NativeMaraVm()) {
            assertEquals(0, vm.loadImage(prog.image()));
            assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
            vm.stepThread(2, 20_000);
            assertTrue(vm.getVirtualDo(0));
        }
    }

    @Test
    void stCtdAndCtud() {
        Project p = stProject("""
                My_CTD(CD := FALSE, LD := TRUE, PV := 2);
                My_CTD(CD := TRUE, LD := FALSE, PV := 2);
                DO0 := NOT My_CTD.Q;
                My_CTD(CD := FALSE, LD := FALSE, PV := 2);
                My_CTD(CD := TRUE, LD := FALSE, PV := 2);
                DO1 := My_CTD.Q;

                C_CTUD(CU := FALSE, CD := FALSE, R := TRUE, PV := 1);
                DO2 := C_CTUD.QD AND NOT C_CTUD.QU;
                """,
                new StVariable(StVariable.Scope.VAR, "dummy", DataType.INT, "0", ""));
        var prog = BytecodeCompiler.compileProgram(p);
        try (NativeMaraVm vm = new NativeMaraVm()) {
            assertEquals(0, vm.loadImage(prog.image()));
            assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
            vm.stepThread(2, 20_000);
            assertTrue(vm.getVirtualDo(0));
            assertTrue(vm.getVirtualDo(1));
            assertTrue(vm.getVirtualDo(2));
        }
    }

    @Test
    void projectCheckerExpandsMacroPoolsAndChecksRetentiveAndArrays() {
        Project p = new Project();
        p.getPages().clear();
        Page macro = new Page("*Zone", IecLanguage.FBD);
        macro.getBlocks().add(new BlockInstance(BlockCatalog.getById("Math.PID"), "P1", 10, 10, 2, 10));
        p.getPages().add(macro);
        BlockCatalog.registerMacroDefinition(macro);

        Page main = new Page("Main", IecLanguage.FBD);
        for (int i = 0; i < 17; i++) {
            main.getBlocks().add(new BlockInstance(BlockCatalog.getById("Macro.User.Zone"), "Z" + i, i * 10, 10, 2, i));
        }
        BlockInstance w1 = new BlockInstance(BlockCatalog.getById("Main.Execution.WriteReg"), "W1", 10, 30, 2, 100);
        w1.getCustomProperties().put("RegisterName", "REG_64");
        w1.getCustomProperties().put("RetentiveEeprom", "true");
        main.getBlocks().add(w1);
        p.getPages().add(main);

        List<Problem> problems = ProjectChecker.check(p);
        assertTrue(problems.stream().anyMatch(pr -> pr.category().equals("Hardware") && pr.message().contains("PID")),
                problems.toString());
        assertTrue(problems.stream().anyMatch(pr -> pr.category().equals("Registers") && pr.message().contains("64")),
                problems.toString());
    }

    @Test
    void tachometerEmitsExpectedEdgeFlagsAndNativePidDerivMatchesAction() {
        String[] edges = {"RISING", "FALLING", "BOTH"};
        int[] expectedFlags = {0, 1, 2};
        for (int idx = 0; idx < edges.length; idx++) {
            Project p = new Project();
            p.getPages().clear();
            Page main = new Page("Main", IecLanguage.FBD);
            BlockInstance tach = new BlockInstance(BlockCatalog.getById("IO.Tachometer"), "T1", 10, 10, 2, 10);
            tach.getCustomProperties().put("TriggerEdge", edges[idx]);
            main.getBlocks().add(tach);
            p.getPages().add(main);

            var prog = BytecodeCompiler.compileProgram(p);
            byte[] img = prog.image();
            int t2Off = java.nio.ByteBuffer.wrap(img).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(44 + 2 * 4);
            assertTrue(t2Off > 0 && t2Off + 1 < img.length);
            assertEquals(NativeMaraVm.OP_TACHOMETER, img[t2Off] & 0xFF);
            assertEquals(expectedFlags[idx], img[t2Off + 1] & 0xFF, "TriggerEdge=" + edges[idx]);
        }

        // Verify NativeMaraVm PID derivative sign for Direct/Reverse x On Measurement/On Error
        for (boolean direct : new boolean[]{false, true}) {
            for (boolean onError : new boolean[]{false, true}) {
                Project p = new Project();
                p.getPages().clear();
                Page main = new Page("Main", IecLanguage.FBD);
                BlockInstance ai = new BlockInstance(BlockCatalog.getById("IO.IREF"), "PvIn", 2, 10, 2, 5);
                ai.setIoRefChannel("AI0");
                BlockInstance pid = new BlockInstance(BlockCatalog.getById("Math.PID"), "Pid1", 10, 10, 2, 10);
                pid.getCustomProperties().put("Action", direct ? "Direct (Cooling)" : "Reverse (Heating)");
                pid.getCustomProperties().put("DerivSource", onError ? "On Error" : "On Measurement");
                pid.getCustomProperties().put("OutMin", "-100");
                pid.getCustomProperties().put("OutMax", "100");
                pid.getCustomProperties().put("DerivFilterTf", "0");
                pid.getInputs().get(2).setConstantValue("50"); // SP
                pid.getInputs().get(3).setConstantValue("0");  // Kp
                pid.getInputs().get(4).setConstantValue("0");  // Ki
                pid.getInputs().get(5).setConstantValue("1");  // Kd
                main.getBlocks().addAll(List.of(ai, pid));
                main.getWires().add(new Wire(ai.getId(), 0, pid.getId(), 1, "wPv",
                        ai.getOutputPinAnchorGrid(0), pid.getInputPinAnchorGrid(1)));
                p.getPages().add(main);

                var prog = BytecodeCompiler.compileProgram(p);
                Integer outSlot = prog.operandToSlot().get("Pid1.Out");
                assertNotNull(outSlot);

                try (NativeMaraVm vm = new NativeMaraVm()) {
                    assertEquals(0, vm.loadImage(prog.image()));
                    assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
                    vm.setVirtualAi(0, 10);
                    assertEquals(0, vm.stepThread(2, 100_000));
                    assertEquals(0.0, vm.readSlotAsDouble(outSlot), 1e-4);

                    vm.setVirtualAi(0, 20);
                    assertEquals(0, vm.stepThread(2, 100_000));
                    double dOut = vm.readSlotAsDouble(outSlot);
                    if (direct) {
                        assertTrue(dOut > 50.0, "Direct PV ramp up should give positive D, got " + dOut);
                    } else {
                        assertTrue(dOut < -50.0, "Reverse PV ramp up should give negative D, got " + dOut);
                    }
                }
            }
        }
    }

    @Test
    void nativeVmWeeklyScheduleUsesHostLocalTime() {
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now();
        int nowMin = now.getHour() * 60 + now.getMinute();
        int onMin = Math.floorMod(nowMin - 5, 1440);
        int offMin = Math.floorMod(nowMin + 5, 1440);

        Project p = new Project();
        p.getPages().clear();
        Page main = new Page("Main", IecLanguage.FBD);
        BlockInstance ws = new BlockInstance(BlockCatalog.getById("Main.Timers.WeeklySchedule"), "Ws1", 10, 10, 2, 10);
        ws.getCustomProperties().put("DaysMask", "1111111");
        ws.getCustomProperties().put("OnTime", String.format("%02d:%02d", onMin / 60, onMin % 60));
        ws.getCustomProperties().put("OffTime", String.format("%02d:%02d", offMin / 60, offMin % 60));
        main.getBlocks().add(ws);
        p.getPages().add(main);

        var prog = BytecodeCompiler.compileProgram(p);
        Integer qSlot = prog.operandToSlot().get("Ws1.Q");
        assertNotNull(qSlot);
        try (NativeMaraVm vm = new NativeMaraVm()) {
            assertEquals(0, vm.loadImage(prog.image()));
            assertEquals(0, vm.setState(NativeMaraVm.RunState.RUNNING));
            assertEquals(0, vm.stepThread(2, 100_000));
            assertEquals(1.0, vm.readSlotAsDouble(qSlot), "WeeklySchedule should be active in local time window");
        }
    }
}
