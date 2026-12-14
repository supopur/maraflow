package cz.maramat.io;

import cz.maramat.classroom.Classroom;
import cz.maramat.classroom.ClassroomCrypto;
import cz.maramat.model.AuditEntry;
import cz.maramat.model.BlockCatalog;
import cz.maramat.model.BlockDefinition;
import cz.maramat.model.BlockInstance;
import cz.maramat.model.Bus;
import cz.maramat.model.DataType;
import cz.maramat.model.EStopConfig;
import cz.maramat.model.GraphicElement;
import cz.maramat.model.HeaderColor;
import cz.maramat.model.IecLanguage;
import cz.maramat.model.LadderElement;
import cz.maramat.model.LadderNode;
import cz.maramat.model.LadderParallel;
import cz.maramat.model.LadderRung;
import cz.maramat.model.Page;
import cz.maramat.model.PinInstance;
import cz.maramat.model.Project;
import cz.maramat.model.StVariable;
import cz.maramat.model.MqttConfig;
import cz.maramat.model.ScopeConfig;
import cz.maramat.model.UnitConfig;
import cz.maramat.model.Wire;

import java.awt.Color;
import java.awt.Point;
import java.awt.geom.Point2D;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Properties;

public final class MflProjectSerializer {

    private MflProjectSerializer() {}

    public static void saveProject(Project project, File file) throws IOException {
        Properties props = new Properties();
        props.setProperty("maraflow.version", Project.VERSION);
        props.setProperty("project.name", project.getProjectName());
        props.setProperty("project.author", project.getAuthor());
        props.setProperty("project.description", project.getDescription());
        props.setProperty("project.targetPlatform", project.getTargetPlatform());
        props.setProperty("project.defaultThreadId", Integer.toString(project.getDefaultThreadId()));
        props.setProperty("project.primaryLanguage", project.getPrimaryLanguage().name());
        props.setProperty("project.pinMapVersion", "2");

        UnitConfig ucfg = project.getUnitConfig();
        props.setProperty("project.unit.name", ucfg.getUnitName());
        props.setProperty("project.unit.stationId", Integer.toString(ucfg.getStationId()));
        props.setProperty("project.unit.ipMode", ucfg.getIpMode().name());
        props.setProperty("project.unit.staticIp", ucfg.getStaticIp());
        props.setProperty("project.unit.subnetMask", ucfg.getSubnetMask());
        props.setProperty("project.unit.gateway", ucfg.getGateway());
        props.setProperty("project.unit.tcpPort", Integer.toString(ucfg.getTcpPort()));
        props.setProperty("project.unit.ntpEnabled", Boolean.toString(ucfg.isNtpEnabled()));
        props.setProperty("project.unit.ntpServer", ucfg.getNtpServer());
        props.setProperty("project.unit.runOutput", ucfg.getRunOutputPin());
        props.setProperty("project.unit.faultOutput", ucfg.getFaultOutputPin());
        props.setProperty("project.unit.estopOutput", ucfg.getEstopOutputPin());
        props.setProperty("project.unit.bootMode", ucfg.getBootMode().name());
        props.setProperty("project.unit.safeOutputsOnStop", Boolean.toString(ucfg.isSafeOutputsOnStop()));
        props.setProperty("project.unit.watchdogEnabled", Boolean.toString(ucfg.isWatchdogEnabled()));
        props.setProperty("project.unit.rs485Mode", ucfg.getRs485Mode().name());
        props.setProperty("project.unit.rs485BaudRate", Integer.toString(ucfg.getRs485BaudRate()));
        props.setProperty("project.unit.modbusMap.count", Integer.toString(ucfg.getModbusSlaveMap().size()));
        for (int mi = 0; mi < ucfg.getModbusSlaveMap().size(); mi++) {
            UnitConfig.ModbusSlaveEntry e = ucfg.getModbusSlaveMap().get(mi);
            String mp = "project.unit.modbusMap." + mi + ".";
            props.setProperty(mp + "table", e.getTable().name());
            props.setProperty(mp + "addr", Integer.toString(e.getModbusAddr()));
            props.setProperty(mp + "target", e.getTargetRef());
            props.setProperty(mp + "readOnly", Boolean.toString(e.isReadOnly()));
        }

        // MQTT publisher (the broker password is deliberately not stored in the project file)
        MqttConfig mq = ucfg.getMqtt();
        props.setProperty("project.unit.mqtt.enabled", Boolean.toString(mq.isEnabled()));
        props.setProperty("project.unit.mqtt.host", mq.getBrokerHost());
        props.setProperty("project.unit.mqtt.port", Integer.toString(mq.getBrokerPort()));
        props.setProperty("project.unit.mqtt.clientId", mq.getClientId());
        props.setProperty("project.unit.mqtt.username", mq.getUsername());
        props.setProperty("project.unit.mqtt.baseTopic", mq.getBaseTopic());
        props.setProperty("project.unit.mqtt.trigger", mq.getTrigger().name());
        props.setProperty("project.unit.mqtt.intervalMs", Integer.toString(mq.getIntervalMs()));
        props.setProperty("project.unit.mqtt.minGapMs", Integer.toString(mq.getMinGapMs()));
        props.setProperty("project.unit.mqtt.keepAliveSec", Integer.toString(mq.getKeepAliveSec()));
        props.setProperty("project.unit.mqtt.map.count", Integer.toString(mq.getPublishMap().size()));
        for (int qi = 0; qi < mq.getPublishMap().size(); qi++) {
            MqttConfig.PublishEntry e = mq.getPublishMap().get(qi);
            String qp = "project.unit.mqtt.map." + qi + ".";
            props.setProperty(qp + "target", e.getTargetRef());
            props.setProperty(qp + "topic", e.getTopicName());
            props.setProperty(qp + "retain", Boolean.toString(e.isRetain()));
            props.setProperty(qp + "deadband", Double.toString(e.getDeadband()));
            props.setProperty(qp + "decimals", Integer.toString(e.getDecimals()));
        }

        saveScopeConfig(props, project.getScopeConfig());

        EStopConfig ecfg = project.getEStopConfig();
        props.setProperty("project.estop.enabled", Boolean.toString(ecfg.isEnabled()));
        props.setProperty("project.estop.mode", ecfg.getMode().name());
        props.setProperty("project.estop.pageName", ecfg.getDedicatedEStopPageName());
        props.setProperty("project.estop.manualReset", Boolean.toString(ecfg.isRequireManualReset()));
        props.setProperty("project.estop.ruleCount", Integer.toString(ecfg.getInputRules().size()));
        for (int ri = 0; ri < ecfg.getInputRules().size(); ri++) {
            EStopConfig.InputRule r = ecfg.getInputRules().get(ri);
            String rp = "project.estop.rule." + ri + ".";
            props.setProperty(rp + "channel", r.getInputChannel());
            props.setProperty(rp + "activeLow", Boolean.toString(r.isActiveLow()));
            props.setProperty(rp + "enabled", Boolean.toString(r.isEnabled()));
            props.setProperty(rp + "desc", r.getDescription());
        }

        int tagIdx = 0;
        for (Map.Entry<String, DataType> tag : project.getSymbolicTags().entrySet()) {
            props.setProperty("project.tag." + tagIdx + ".name", tag.getKey());
            props.setProperty("project.tag." + tagIdx + ".type", tag.getValue().name());
            props.setProperty("project.tag." + tagIdx + ".desc",
                    project.getSymbolicTagDescriptions().getOrDefault(tag.getKey(), ""));
            tagIdx++;
        }
        props.setProperty("project.tagCount", Integer.toString(tagIdx));

        props.setProperty("project.pageCount", Integer.toString(project.getPages().size()));

        for (int pi = 0; pi < project.getPages().size(); pi++) {
            Page page = project.getPages().get(pi);
            String pfx = "page." + pi + ".";
            props.setProperty(pfx + "name", page.getName());
            props.setProperty(pfx + "language", page.getLanguage().name());
            props.setProperty(pfx + "eStopPage", Boolean.toString(page.isEStopPage()));
            props.setProperty(pfx + "stThreadId", Integer.toString(page.getStThreadId()));
            props.setProperty(pfx + "stOrder", Integer.toString(page.getStOrder()));
            props.setProperty(pfx + "stCode", page.getStCode());
            props.setProperty(pfx + "stVarCount", Integer.toString(page.getStVariables().size()));
            for (int vi = 0; vi < page.getStVariables().size(); vi++) {
                StVariable sv = page.getStVariables().get(vi);
                String vp = pfx + "stVar." + vi + ".";
                props.setProperty(vp + "scope", sv.getScope().name());
                props.setProperty(vp + "name", sv.getName());
                props.setProperty(vp + "type", sv.getDataType().name());
                props.setProperty(vp + "init", sv.getInitialValue());
                props.setProperty(vp + "desc", sv.getDescription());
            }
            props.setProperty(pfx + "blockCount", Integer.toString(page.getBlocks().size()));

            for (int bi = 0; bi < page.getBlocks().size(); bi++) {
                saveBlockInstance(props, pfx + "block." + bi + ".", page.getBlocks().get(bi));
            }

            props.setProperty(pfx + "wireCount", Integer.toString(page.getWires().size()));
            for (int wi = 0; wi < page.getWires().size(); wi++) {
                Wire w = page.getWires().get(wi);
                String wp = pfx + "wire." + wi + ".";
                props.setProperty(wp + "netName", w.getNetName());
                props.setProperty(wp + "customNetName", Boolean.toString(w.isCustomNetName()));
                props.setProperty(wp + "srcBlock", w.getSourceBlockId());
                props.setProperty(wp + "srcPin", Integer.toString(w.getSourcePinIndex()));
                props.setProperty(wp + "dstBlock", w.getTargetBlockId());
                props.setProperty(wp + "dstPin", Integer.toString(w.getTargetPinIndex()));
                props.setProperty(wp + "hidden", Boolean.toString(w.isHidden()));
                props.setProperty(wp + "userEditedRoute", Boolean.toString(w.isUserEditedRoute()));
                props.setProperty(wp + "busId", w.getBusId() == null ? "" : w.getBusId());
                StringBuilder pts = new StringBuilder();
                for (int k = 0; k < w.getGridPoints().size(); k++) {
                    if (k > 0) pts.append(";");
                    Point2D.Double pt = w.getGridPoints().get(k);
                    if (pt.x == Math.floor(pt.x) && pt.y == Math.floor(pt.y)) {
                        pts.append((long) pt.x).append(",").append((long) pt.y);
                    } else {
                        pts.append(pt.x).append(",").append(pt.y);
                    }
                }
                props.setProperty(wp + "points", pts.toString());
            }

            props.setProperty(pfx + "busCount", Integer.toString(page.getBusses().size()));
            for (int bi2 = 0; bi2 < page.getBusses().size(); bi2++) {
                Bus bus = page.getBusses().get(bi2);
                String bp = pfx + "bus." + bi2 + ".";
                props.setProperty(bp + "name", bus.getName());
                props.setProperty(bp + "userEditedRoute", Boolean.toString(bus.isUserEditedRoute()));
                StringBuilder pts = new StringBuilder();
                for (int k = 0; k < bus.getGridPoints().size(); k++) {
                    if (k > 0) pts.append(";");
                    Point2D.Double pt = bus.getGridPoints().get(k);
                    if (pt.x == Math.floor(pt.x) && pt.y == Math.floor(pt.y)) {
                        pts.append((long) pt.x).append(",").append((long) pt.y);
                    } else {
                        pts.append(pt.x).append(",").append(pt.y);
                    }
                }
                props.setProperty(bp + "points", pts.toString());
            }

            props.setProperty(pfx + "graphicCount", Integer.toString(page.getGraphics().size()));
            for (int gi = 0; gi < page.getGraphics().size(); gi++) {
                GraphicElement g = page.getGraphics().get(gi);
                String gp = pfx + "graphic." + gi + ".";
                props.setProperty(gp + "kind", g.getKind().name());
                props.setProperty(gp + "gridX", Integer.toString(g.getGridX()));
                props.setProperty(gp + "gridY", Integer.toString(g.getGridY()));
                props.setProperty(gp + "gridW", Integer.toString(g.getGridW()));
                props.setProperty(gp + "gridH", Integer.toString(g.getGridH()));
                props.setProperty(gp + "strokeRgb", Integer.toString(g.getStrokeColor().getRGB()));
                props.setProperty(gp + "fillRgb", Integer.toString(g.getFillColor().getRGB()));
                props.setProperty(gp + "filled", Boolean.toString(g.isFilled()));
                props.setProperty(gp + "strokeWidth", Integer.toString(g.getStrokeWidth()));
                props.setProperty(gp + "dashed", Boolean.toString(g.isDashed()));
                props.setProperty(gp + "ngonSides", Integer.toString(g.getNgonSides()));
                props.setProperty(gp + "text", g.getText());
                props.setProperty(gp + "fontSize", Integer.toString(g.getFontSize()));
                props.setProperty(gp + "boundTargetPin", g.getBoundTargetPin());
                props.setProperty(gp + "toggleButton", Boolean.toString(g.isToggleButton()));
                props.setProperty(gp + "indicatorEnabled", Boolean.toString(g.isIndicatorEnabled()));
                props.setProperty(gp + "indicatorPin", g.getIndicatorPin());
                props.setProperty(gp + "indicatorActiveColor", Integer.toString(g.getIndicatorActiveColor().getRGB()));
                props.setProperty(gp + "indicatorInactiveColor", Integer.toString(g.getIndicatorInactiveColor().getRGB()));
            }

            // Save Ladder Rungs
            props.setProperty(pfx + "rungCount", Integer.toString(page.getRungs().size()));
            for (int ri = 0; ri < page.getRungs().size(); ri++) {
                LadderRung rung = page.getRungs().get(ri);
                String rp = pfx + "rung." + ri + ".";
                props.setProperty(rp + "id", rung.getId());
                props.setProperty(rp + "comment", rung.getComment());
                props.setProperty(rp + "threadId", Integer.toString(rung.getThreadId()));
                props.setProperty(rp + "order", Integer.toString(rung.getOrder()));

                saveLadderSeries(props, rp + "net.", rung.getNetwork());
            }
        }

        boolean addedAudit = false;
        byte[] fileBytes;
        if (project.isProtectedProject()) {
            Classroom classroom = Classroom.current();
            project.getAuditTrail().add(classroom.auditEntry("saved"));
            addedAudit = true;
            writeAuditTrail(props, project.getAuditTrail());
            java.io.ByteArrayOutputStream xml = new java.io.ByteArrayOutputStream();
            props.storeToXML(xml, "Maraflow PLC Project (.mfl)", "UTF-8");
            try {
                fileBytes = classroom.seal(xml.toByteArray(), project.getProtectedOwnerMachine());
            } catch (IOException ex) {
                project.getAuditTrail().removeLast();
                throw ex;
            }
        } else {
            java.io.ByteArrayOutputStream xml = new java.io.ByteArrayOutputStream();
            props.storeToXML(xml, "Maraflow PLC Project (.mfl)", "UTF-8");
            fileBytes = xml.toByteArray();
        }

        java.nio.file.Path targetPath = file.toPath();
        java.nio.file.Path parentDir = targetPath.getParent();
        if (parentDir != null) {
            java.nio.file.Files.createDirectories(parentDir);
        }
        java.util.Set<java.nio.file.attribute.PosixFilePermission> existingPerms = null;
        try {
            if (java.nio.file.Files.exists(targetPath)) {
                existingPerms = java.nio.file.Files.getPosixFilePermissions(targetPath);
            } else {
                existingPerms = java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--");
            }
        } catch (UnsupportedOperationException | IOException ignored) {}
        java.nio.file.Path tmpPath = java.nio.file.Files.createTempFile(
                parentDir != null ? parentDir : java.nio.file.Path.of("."),
                ".maraflow_save_", ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(tmpPath.toFile())) {
                out.write(fileBytes);
            }
            if (existingPerms != null) {
                try {
                    java.nio.file.Files.setPosixFilePermissions(tmpPath, existingPerms);
                } catch (UnsupportedOperationException | IOException ignored) {}
            }
            try {
                java.nio.file.Files.move(tmpPath, targetPath,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                java.nio.file.Files.move(tmpPath, targetPath,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException ex) {
            if (addedAudit && !project.getAuditTrail().isEmpty()) {
                project.getAuditTrail().removeLast();
            }
            throw ex;
        } finally {
            java.nio.file.Files.deleteIfExists(tmpPath);
        }
        project.setProjectFile(file);
        project.setDirty(false);
    }

    private static void saveScopeConfig(Properties props, ScopeConfig sc) {
        String sp = "project.scope.";
        props.setProperty(sp + "window", Double.toString(sc.getWindowSeconds()));
        props.setProperty(sp + "trigger.mode", sc.getTriggerMode().name());
        props.setProperty(sp + "trigger.edge", sc.getTriggerEdge().name());
        props.setProperty(sp + "trigger.ref", sc.getTriggerRef());
        props.setProperty(sp + "trigger.level", Double.toString(sc.getTriggerLevel()));
        props.setProperty(sp + "trigger.position", Double.toString(sc.getTriggerPosition()));
        for (int i = 0; i < ScopeConfig.MAX_PANES; i++) {
            ScopeConfig.PaneScale ps = sc.getPaneScale(i);
            props.setProperty(sp + "pane." + i + ".auto", Boolean.toString(ps.isAuto()));
            props.setProperty(sp + "pane." + i + ".min", Double.toString(ps.getMin()));
            props.setProperty(sp + "pane." + i + ".max", Double.toString(ps.getMax()));
        }
        props.setProperty(sp + "channelCount", Integer.toString(sc.getChannels().size()));
        for (int i = 0; i < sc.getChannels().size(); i++) {
            ScopeConfig.Channel c = sc.getChannels().get(i);
            String cp = sp + "channel." + i + ".";
            props.setProperty(cp + "ref", c.getRef());
            props.setProperty(cp + "color", String.format("%06X", c.getRgb()));
            props.setProperty(cp + "visible", Boolean.toString(c.isVisible()));
            props.setProperty(cp + "pane", Integer.toString(c.getPane()));
        }
    }

    private static void loadScopeConfig(Properties props, ScopeConfig sc) {
        String sp = "project.scope.";
        try {
            sc.setWindowSeconds(Double.parseDouble(props.getProperty(sp + "window", "10")));
            sc.setTriggerLevel(Double.parseDouble(props.getProperty(sp + "trigger.level", "0.5")));
            sc.setTriggerPosition(Double.parseDouble(props.getProperty(sp + "trigger.position", "0.2")));
        } catch (NumberFormatException ignored) {}
        try {
            sc.setTriggerMode(ScopeConfig.TriggerMode.valueOf(props.getProperty(sp + "trigger.mode", "OFF")));
        } catch (IllegalArgumentException ignored) {}
        try {
            sc.setTriggerEdge(ScopeConfig.TriggerEdge.valueOf(props.getProperty(sp + "trigger.edge", "RISING")));
        } catch (IllegalArgumentException ignored) {}
        sc.setTriggerRef(props.getProperty(sp + "trigger.ref", ""));
        for (int i = 0; i < ScopeConfig.MAX_PANES; i++) {
            ScopeConfig.PaneScale ps = sc.getPaneScale(i);
            ps.setAuto(Boolean.parseBoolean(props.getProperty(sp + "pane." + i + ".auto", "true")));
            try {
                ps.setRange(Double.parseDouble(props.getProperty(sp + "pane." + i + ".min", "0")),
                        Double.parseDouble(props.getProperty(sp + "pane." + i + ".max", "10")));
            } catch (NumberFormatException ignored) {}
        }
        sc.getChannels().clear();
        int count;
        try {
            count = Integer.parseInt(props.getProperty(sp + "channelCount", "0"));
        } catch (NumberFormatException e) {
            count = 0;
        }
        for (int i = 0; i < Math.min(count, ScopeConfig.MAX_CHANNELS); i++) {
            String cp = sp + "channel." + i + ".";
            String ref = props.getProperty(cp + "ref", "").trim();
            if (ref.isEmpty() || sc.findChannel(ref) != null) continue;
            int rgb;
            int pane;
            try {
                rgb = Integer.parseInt(props.getProperty(cp + "color", "0055CC"), 16);
                pane = Integer.parseInt(props.getProperty(cp + "pane", "0"));
            } catch (NumberFormatException e) {
                rgb = 0x0055CC;
                pane = 0;
            }
            ScopeConfig.Channel c = new ScopeConfig.Channel(ref, rgb & 0xFFFFFF, 0);
            c.setPane(pane);
            c.setVisible(Boolean.parseBoolean(props.getProperty(cp + "visible", "true")));
            sc.getChannels().add(c);
        }
    }

    /**
     * A network is saved as a series list: {@code n} nodes, each either an element or a parallel
     * group ({@code par=1}) with {@code b} branches, every branch again a series list.
     */
    private static void saveLadderSeries(Properties props, String sp, List<LadderNode> series) {
        props.setProperty(sp + "n", Integer.toString(series.size()));
        for (int i = 0; i < series.size(); i++) {
            String np = sp + i + ".";
            if (series.get(i) instanceof LadderParallel par) {
                props.setProperty(np + "par", "1");
                props.setProperty(np + "id", par.getId());
                props.setProperty(np + "b", Integer.toString(par.getBranches().size()));
                for (int bi = 0; bi < par.getBranches().size(); bi++) {
                    saveLadderSeries(props, np + "b" + bi + ".", par.getBranches().get(bi));
                }
            } else if (series.get(i) instanceof LadderElement el) {
                saveLadderElement(props, np, el);
            }
        }
    }

    private static void loadLadderSeries(Properties props, String sp, List<LadderNode> series) throws IOException {
        int n = Integer.parseInt(props.getProperty(sp + "n", "0"));
        for (int i = 0; i < n; i++) {
            String np = sp + i + ".";
            if ("1".equals(props.getProperty(np + "par"))) {
                LadderParallel par = new LadderParallel();
                par.setId(props.getProperty(np + "id", par.getId()));
                int bc = Integer.parseInt(props.getProperty(np + "b", "0"));
                for (int bi = 0; bi < bc; bi++) {
                    loadLadderSeries(props, np + "b" + bi + ".", par.addBranch());
                }
                series.add(par);
            } else {
                series.add(loadLadderElement(props, np, i));
            }
        }
    }

    private static void saveLadderElement(Properties props, String ep, LadderElement el) {
        props.setProperty(ep + "id", el.getId());
        props.setProperty(ep + "kind", el.getKind().name());
        props.setProperty(ep + "operand", el.getOperand());
        props.setProperty(ep + "srcOperand", el.getSourceOperand());
        props.setProperty(ep + "comment", el.getComment());
        if (el.getKind() == LadderElement.Kind.FUNCTION_BLOCK && el.getBlockInstance() != null) {
            saveBlockInstance(props, ep + "fb.", el.getBlockInstance());
        }
    }

    private static void saveBlockInstance(Properties props, String bp, BlockInstance b) {
        props.setProperty(bp + "id", b.getId());
        props.setProperty(bp + "defId", b.getDefinitionId());
        props.setProperty(bp + "typeName", b.getTypeName());
        props.setProperty(bp + "name", b.getName());
        props.setProperty(bp + "gridX", Integer.toString(b.getGridX()));
        props.setProperty(bp + "gridY", Integer.toString(b.getGridY()));
        props.setProperty(bp + "threadId", Integer.toString(b.getThreadId()));
        props.setProperty(bp + "order", Integer.toString(b.getOrder()));
        props.setProperty(bp + "color", b.getHeaderColor().getLabel());
        props.setProperty(bp + "description", b.getDescription());

        int propIdx = 0;
        for (Map.Entry<String, String> entry : b.getCustomProperties().entrySet()) {
            props.setProperty(bp + "prop." + propIdx + ".k", entry.getKey());
            props.setProperty(bp + "prop." + propIdx + ".v", entry.getValue());
            propIdx++;
        }
        props.setProperty(bp + "propCount", Integer.toString(propIdx));

        props.setProperty(bp + "inCount", Integer.toString(b.getInputs().size()));
        for (int ii = 0; ii < b.getInputs().size(); ii++) {
            PinInstance pin = b.getInputs().get(ii);
            props.setProperty(bp + "in." + ii + ".short", pin.getShortName());
            props.setProperty(bp + "in." + ii + ".full", pin.getFullName());
            props.setProperty(bp + "in." + ii + ".type", pin.getDataType().name());
            props.setProperty(bp + "in." + ii + ".const", pin.getConstantValue());
            if (!pin.getLadderOperand().isEmpty()) props.setProperty(bp + "in." + ii + ".lop", pin.getLadderOperand());
            if (pin.isNegated()) {
                props.setProperty(bp + "in." + ii + ".negated", "true");
            }
        }

        props.setProperty(bp + "outCount", Integer.toString(b.getOutputs().size()));
        for (int oi = 0; oi < b.getOutputs().size(); oi++) {
            PinInstance pin = b.getOutputs().get(oi);
            props.setProperty(bp + "out." + oi + ".short", pin.getShortName());
            props.setProperty(bp + "out." + oi + ".full", pin.getFullName());
            props.setProperty(bp + "out." + oi + ".type", pin.getDataType().name());
            props.setProperty(bp + "out." + oi + ".const", pin.getConstantValue());
            if (!pin.getLadderOperand().isEmpty()) props.setProperty(bp + "out." + oi + ".lop", pin.getLadderOperand());
            if (pin.isNegated()) {
                props.setProperty(bp + "out." + oi + ".negated", "true");
            }
        }
    }

    private static void writeAuditTrail(Properties props, List<AuditEntry> trail) {
        props.setProperty("classroom.audit.count", Integer.toString(trail.size()));
        for (int i = 0; i < trail.size(); i++) {
            props.setProperty("classroom.audit." + i, trail.get(i).encode());
        }
    }

    private static List<AuditEntry> readAuditTrail(Properties props) {
        List<AuditEntry> trail = new java.util.ArrayList<>();
        int n = Integer.parseInt(props.getProperty("classroom.audit.count", "0"));
        for (int i = 0; i < n; i++) {
            String line = props.getProperty("classroom.audit." + i);
            AuditEntry e = line == null ? null : AuditEntry.decode(line);
            if (e != null) trail.add(e);
        }
        return trail;
    }

    public static Project loadProject(File file) throws IOException {
        byte[] fileBytes = java.nio.file.Files.readAllBytes(file.toPath());
        Properties props = new Properties();
        Classroom.Opened opened = null;
        if (ClassroomCrypto.isSealed(fileBytes)) {
            opened = Classroom.current().unseal(fileBytes);
            fileBytes = opened.plaintext();
        }
        props.loadFromXML(new java.io.ByteArrayInputStream(fileBytes));
        Project project = new Project();
        project.getPages().clear();
        project.setProjectFile(file);
        if (opened != null) {
            project.setProtectedProject(true);
            project.setProtectedOwnerMachine(opened.ownMachine() ? null : opened.machineId());
            project.getAuditTrail().addAll(readAuditTrail(props));
            project.getAuditTrail().add(Classroom.current().auditEntry("opened"));
        }
        project.setProjectName(props.getProperty("project.name", "test"));
        project.setAuthor(props.getProperty("project.author", ""));
        project.setDescription(props.getProperty("project.description", ""));
        project.setTargetPlatform(props.getProperty("project.targetPlatform", "Duino - S"));
        project.setDefaultThreadId(Integer.parseInt(props.getProperty("project.defaultThreadId", "2")));
        project.setPrimaryLanguage(IecLanguage.fromCode(props.getProperty("project.primaryLanguage", "FBD")));
        int pinMapVersion = Integer.parseInt(props.getProperty("project.pinMapVersion", "1"));

        UnitConfig ucfg = project.getUnitConfig();
        ucfg.setUnitName(props.getProperty("project.unit.name", "PLC-1"));
        ucfg.setStationId(Integer.parseInt(props.getProperty("project.unit.stationId", "1")));
        try {
            ucfg.setIpMode(UnitConfig.IpMode.valueOf(props.getProperty("project.unit.ipMode", UnitConfig.IpMode.DHCP.name())));
        } catch (IllegalArgumentException ignored) {}
        ucfg.setStaticIp(props.getProperty("project.unit.staticIp", "192.168.1.50"));
        ucfg.setSubnetMask(props.getProperty("project.unit.subnetMask", "255.255.255.0"));
        ucfg.setGateway(props.getProperty("project.unit.gateway", "192.168.1.1"));
        ucfg.setTcpPort(Integer.parseInt(props.getProperty("project.unit.tcpPort", "5020")));
        ucfg.setNtpEnabled(Boolean.parseBoolean(props.getProperty("project.unit.ntpEnabled", "false")));
        ucfg.setNtpServer(props.getProperty("project.unit.ntpServer", "pool.ntp.org"));
        ucfg.setRunOutputPin(props.getProperty("project.unit.runOutput", "None"));
        ucfg.setFaultOutputPin(props.getProperty("project.unit.faultOutput", "None"));
        ucfg.setEstopOutputPin(props.getProperty("project.unit.estopOutput", "None"));
        try {
            ucfg.setBootMode(UnitConfig.BootMode.valueOf(props.getProperty("project.unit.bootMode", UnitConfig.BootMode.AUTO_RUN.name())));
        } catch (IllegalArgumentException ignored) {}
        ucfg.setSafeOutputsOnStop(Boolean.parseBoolean(props.getProperty("project.unit.safeOutputsOnStop", "true")));
        ucfg.setWatchdogEnabled(Boolean.parseBoolean(props.getProperty("project.unit.watchdogEnabled", "true")));
        try {
            ucfg.setRs485Mode(UnitConfig.Rs485Mode.valueOf(props.getProperty("project.unit.rs485Mode", UnitConfig.Rs485Mode.MARAPROT.name())));
        } catch (IllegalArgumentException ignored) {}
        try {
            ucfg.setRs485BaudRate(Integer.parseInt(props.getProperty("project.unit.rs485BaudRate", "115200")));
        } catch (NumberFormatException ignored) {}
        ucfg.getModbusSlaveMap().clear();
        String mbCountStr = props.getProperty("project.unit.modbusMap.count");
        if (mbCountStr != null) {
            try {
                int mbCount = Integer.parseInt(mbCountStr);
                for (int mi = 0; mi < mbCount; mi++) {
                    String mp = "project.unit.modbusMap." + mi + ".";
                    UnitConfig.ModbusTable tbl = UnitConfig.ModbusTable.HOLDING_REGISTER;
                    try {
                        tbl = UnitConfig.ModbusTable.valueOf(props.getProperty(mp + "table", UnitConfig.ModbusTable.HOLDING_REGISTER.name()));
                    } catch (IllegalArgumentException ignored) {}
                    int addr = Integer.parseInt(props.getProperty(mp + "addr", "0"));
                    String target = props.getProperty(mp + "target", "DI0");
                    boolean ro = Boolean.parseBoolean(props.getProperty(mp + "readOnly", "false"));
                    ucfg.getModbusSlaveMap().add(new UnitConfig.ModbusSlaveEntry(tbl, addr, target, ro));
                }
            } catch (NumberFormatException ignored) {}
        }

        MqttConfig mq = ucfg.getMqtt();
        mq.setEnabled(Boolean.parseBoolean(props.getProperty("project.unit.mqtt.enabled", "false")));
        mq.setBrokerHost(props.getProperty("project.unit.mqtt.host", ""));
        mq.setClientId(props.getProperty("project.unit.mqtt.clientId", ""));
        mq.setUsername(props.getProperty("project.unit.mqtt.username", ""));
        mq.setBaseTopic(props.getProperty("project.unit.mqtt.baseTopic", "plc"));
        try {
            mq.setTrigger(MqttConfig.Trigger.valueOf(props.getProperty("project.unit.mqtt.trigger", MqttConfig.Trigger.BOTH.name())));
        } catch (IllegalArgumentException ignored) {}
        try {
            mq.setBrokerPort(Integer.parseInt(props.getProperty("project.unit.mqtt.port", "1883")));
            mq.setIntervalMs(Integer.parseInt(props.getProperty("project.unit.mqtt.intervalMs", "5000")));
            mq.setMinGapMs(Integer.parseInt(props.getProperty("project.unit.mqtt.minGapMs", "200")));
            mq.setKeepAliveSec(Integer.parseInt(props.getProperty("project.unit.mqtt.keepAliveSec", "60")));
        } catch (NumberFormatException ignored) {}
        mq.getPublishMap().clear();
        try {
            int mqCount = Integer.parseInt(props.getProperty("project.unit.mqtt.map.count", "0"));
            for (int qi = 0; qi < Math.min(mqCount, MqttConfig.MAX_ENTRIES); qi++) {
                String qp = "project.unit.mqtt.map." + qi + ".";
                mq.getPublishMap().add(new MqttConfig.PublishEntry(
                        props.getProperty(qp + "target", "DI2"),
                        props.getProperty(qp + "topic", ""),
                        Boolean.parseBoolean(props.getProperty(qp + "retain", "false")),
                        Double.parseDouble(props.getProperty(qp + "deadband", "0")),
                        Integer.parseInt(props.getProperty(qp + "decimals", "2"))));
            }
        } catch (NumberFormatException ignored) {}

        loadScopeConfig(props, project.getScopeConfig());

        EStopConfig ecfg = project.getEStopConfig();
        ecfg.setEnabled(Boolean.parseBoolean(props.getProperty("project.estop.enabled", "false")));
        try {
            ecfg.setMode(EStopConfig.Mode.valueOf(props.getProperty("project.estop.mode", EStopConfig.Mode.DISABLE_OUTPUTS_AND_STOP.name())));
        } catch (IllegalArgumentException ignored) {}
        ecfg.setDedicatedEStopPageName(props.getProperty("project.estop.pageName", "!EStop"));
        ecfg.setRequireManualReset(Boolean.parseBoolean(props.getProperty("project.estop.manualReset", "true")));
        String ruleCountStr = props.getProperty("project.estop.ruleCount");
        if (ruleCountStr != null) {
            int rCount = Integer.parseInt(ruleCountStr);
            ecfg.getInputRules().clear();
            for (int ri = 0; ri < rCount; ri++) {
                String rp = "project.estop.rule." + ri + ".";
                String ch = props.getProperty(rp + "channel", "DI0");
                boolean activeLow = Boolean.parseBoolean(props.getProperty(rp + "activeLow", "true"));
                boolean enabled = Boolean.parseBoolean(props.getProperty(rp + "enabled", "true"));
                String desc = props.getProperty(rp + "desc", "");
                ecfg.getInputRules().add(new EStopConfig.InputRule(ch, activeLow, enabled, desc));
            }
        }

        if (props.containsKey("project.tagCount")) {
            int tagCount = Integer.parseInt(props.getProperty("project.tagCount", "0"));
            project.getSymbolicTags().clear();
            project.getSymbolicTagDescriptions().clear();
            for (int ti = 0; ti < tagCount; ti++) {
                String tName = props.getProperty("project.tag." + ti + ".name");
                String tType = props.getProperty("project.tag." + ti + ".type", "BOOL");
                String tDesc = props.getProperty("project.tag." + ti + ".desc", "");
                if (tName != null && !tName.isBlank()) {
                    project.putSymbolicTag(tName, DataType.valueOf(tType), tDesc);
                }
            }
        }

        int pageCount = Integer.parseInt(props.getProperty("project.pageCount", "1"));
        for (int pi = 0; pi < pageCount; pi++) {
            String pfx = "page." + pi + ".";
            IecLanguage lang = IecLanguage.fromCode(props.getProperty(pfx + "language", "FBD"));
            Page page = new Page(props.getProperty(pfx + "name", "Page " + (pi + 1)), lang);
            page.setEStopPage(Boolean.parseBoolean(props.getProperty(pfx + "eStopPage", Boolean.toString(page.isEStopPage()))));
            page.setStThreadId(Integer.parseInt(props.getProperty(pfx + "stThreadId", "2")));
            page.setStOrder(Integer.parseInt(props.getProperty(pfx + "stOrder", "10")));
            page.setStCode(props.getProperty(pfx + "stCode", ""));
            int stVarCount = Integer.parseInt(props.getProperty(pfx + "stVarCount", "0"));
            for (int vi = 0; vi < stVarCount; vi++) {
                String vp = pfx + "stVar." + vi + ".";
                StVariable.Scope scope = StVariable.Scope.VAR;
                try {
                    scope = StVariable.Scope.valueOf(props.getProperty(vp + "scope", "VAR"));
                } catch (IllegalArgumentException ignored) {}
                DataType dt = DataType.INT;
                try {
                    dt = DataType.valueOf(props.getProperty(vp + "type", "INT"));
                } catch (IllegalArgumentException ignored) {}
                page.getStVariables().add(new StVariable(
                        scope,
                        props.getProperty(vp + "name", "Var" + (vi + 1)),
                        dt,
                        props.getProperty(vp + "init", "0"),
                        props.getProperty(vp + "desc", "")
                ));
            }

            int blockCount = Integer.parseInt(props.getProperty(pfx + "blockCount", "0"));
            for (int bi = 0; bi < blockCount; bi++) {
                BlockInstance loaded = loadBlockInstance(props, pfx + "block." + bi + ".", bi);
                if (pinMapVersion < 2 && "IO.PWM".equals(loaded.getDefinitionId())) {
                    String oldCh = loaded.getCustomProperties().getOrDefault("Channel", "PWM0");
                    loaded.getCustomProperties().put("Channel", cz.maramat.model.TargetPinMap.migrateLegacyPwmChannel(oldCh));
                    loaded.getCustomProperties().putIfAbsent("PwmMode", "Hardware Timer");
                }
                page.getBlocks().add(loaded);
            }

            int wireCount = Integer.parseInt(props.getProperty(pfx + "wireCount", "0"));
            for (int wi = 0; wi < wireCount; wi++) {
                String wp = pfx + "wire." + wi + ".";
                String srcB = props.getProperty(wp + "srcBlock", "");
                int srcP = Integer.parseInt(props.getProperty(wp + "srcPin", "0"));
                String dstB = props.getProperty(wp + "dstBlock", "");
                int dstP = Integer.parseInt(props.getProperty(wp + "dstPin", "0"));
                String netName = props.getProperty(wp + "netName", "Net");
                Wire w = new Wire(srcB, srcP, dstB, dstP, netName, new Point(0, 0), new Point(1, 0));
                w.setNetName(netName, Boolean.parseBoolean(props.getProperty(wp + "customNetName", "false")));
                w.setHidden(Boolean.parseBoolean(props.getProperty(wp + "hidden", "false")));
                w.setUserEditedRoute(Boolean.parseBoolean(props.getProperty(wp + "userEditedRoute", "false")));
                String busId = props.getProperty(wp + "busId", "");
                w.setBusId(busId.isEmpty() ? null : busId);

                String ptsStr = props.getProperty(wp + "points", "");
                if (!ptsStr.isEmpty()) {
                    w.getGridPoints().clear();
                    for (String tok : ptsStr.split(";")) {
                        String[] xy = tok.split(",");
                        if (xy.length == 2) {
                            w.getGridPoints().add(new Point2D.Double(Double.parseDouble(xy[0]), Double.parseDouble(xy[1])));
                        }
                    }
                }
                page.getWires().add(w);
            }

            int busCount = Integer.parseInt(props.getProperty(pfx + "busCount", "0"));
            for (int bi2 = 0; bi2 < busCount; bi2++) {
                String bp = pfx + "bus." + bi2 + ".";
                String busName = props.getProperty(bp + "name", "");
                if (busName.isEmpty()) continue;
                Bus bus = new Bus(busName, new Point2D.Double(0, 0), new Point2D.Double(1, 0));
                bus.setUserEditedRoute(Boolean.parseBoolean(props.getProperty(bp + "userEditedRoute", "false")));
                String ptsStr = props.getProperty(bp + "points", "");
                if (!ptsStr.isEmpty()) {
                    bus.getGridPoints().clear();
                    for (String tok : ptsStr.split(";")) {
                        String[] xy = tok.split(",");
                        if (xy.length == 2) {
                            bus.getGridPoints().add(new Point2D.Double(Double.parseDouble(xy[0]), Double.parseDouble(xy[1])));
                        }
                    }
                }
                page.getBusses().add(bus);
            }

            int graphicCount = Integer.parseInt(props.getProperty(pfx + "graphicCount", "0"));
            for (int gi = 0; gi < graphicCount; gi++) {
                String gp = pfx + "graphic." + gi + ".";
                GraphicElement.Kind kind = GraphicElement.Kind.valueOf(props.getProperty(gp + "kind", "RECTANGLE"));
                int gx = Integer.parseInt(props.getProperty(gp + "gridX", "5"));
                int gy = Integer.parseInt(props.getProperty(gp + "gridY", "5"));
                int gw = Integer.parseInt(props.getProperty(gp + "gridW", "6"));
                int gh = Integer.parseInt(props.getProperty(gp + "gridH", "4"));
                GraphicElement g = new GraphicElement(kind, gx, gy, gw, gh);
                g.setStrokeColor(new Color(Integer.parseInt(props.getProperty(gp + "strokeRgb", "-13421773")), true));
                g.setFillColor(new Color(Integer.parseInt(props.getProperty(gp + "fillRgb", "-984840")), true));
                g.setFilled(Boolean.parseBoolean(props.getProperty(gp + "filled", "false")));
                g.setStrokeWidth(Integer.parseInt(props.getProperty(gp + "strokeWidth", "1")));
                g.setDashed(Boolean.parseBoolean(props.getProperty(gp + "dashed", "false")));
                g.setNgonSides(Integer.parseInt(props.getProperty(gp + "ngonSides", "6")));
                g.setText(props.getProperty(gp + "text", "Label"));
                g.setFontSize(Integer.parseInt(props.getProperty(gp + "fontSize", "11")));
                g.setBoundTargetPin(props.getProperty(gp + "boundTargetPin", ""));
                g.setToggleButton(Boolean.parseBoolean(props.getProperty(gp + "toggleButton", "false")));
                g.setIndicatorEnabled(Boolean.parseBoolean(props.getProperty(gp + "indicatorEnabled", "false")));
                g.setIndicatorPin(props.getProperty(gp + "indicatorPin", ""));
                String actRgb = props.getProperty(gp + "indicatorActiveColor");
                if (actRgb != null) {
                    try { g.setIndicatorActiveColor(new Color(Integer.parseInt(actRgb), true)); } catch (Exception ignored) {}
                }
                String inactRgb = props.getProperty(gp + "indicatorInactiveColor");
                if (inactRgb != null) {
                    try { g.setIndicatorInactiveColor(new Color(Integer.parseInt(inactRgb), true)); } catch (Exception ignored) {}
                }
                page.getGraphics().add(g);
            }

            int rungCount = Integer.parseInt(props.getProperty(pfx + "rungCount", "0"));
            for (int ri = 0; ri < rungCount; ri++) {
                String rp = pfx + "rung." + ri + ".";
                int tid = Integer.parseInt(props.getProperty(rp + "threadId", "2"));
                int ord = Integer.parseInt(props.getProperty(rp + "order", Integer.toString((ri + 1) * 10)));
                String comment = props.getProperty(rp + "comment", "");
                LadderRung rung = new LadderRung(tid, ord, comment);
                rung.setId(props.getProperty(rp + "id", rung.getId()));

                loadLadderSeries(props, rp + "net.", rung.getNetwork());

                page.getRungs().add(rung);
            }

            project.getPages().add(page);
        }
        if (project.getPages().isEmpty()) {
            project.getPages().add(new Page("Page 1", IecLanguage.FBD));
        }
        project.setDirty(false);
        BlockCatalog.syncMacrosFromProject(project);
        return project;
    }

    private static LadderElement loadLadderElement(Properties props, String ep, int indexHint) throws IOException {
        LadderElement.Kind kind = LadderElement.Kind.valueOf(
                props.getProperty(ep + "kind", LadderElement.Kind.NO_CONTACT.name())
        );
        String operand = props.getProperty(ep + "operand", kind.isCoil() ? "DO0" : "DI0");
        String srcOperand = props.getProperty(ep + "srcOperand", "AI0");
        LadderElement el;
        if (kind == LadderElement.Kind.FUNCTION_BLOCK) {
            BlockInstance fb = loadBlockInstance(props, ep + "fb.", indexHint);
            el = new LadderElement(fb);
        } else {
            el = new LadderElement(kind, srcOperand, operand);
            if (operand.isEmpty()) el.setOperand("");
            if (srcOperand.isEmpty()) el.setSourceOperand("");
        }
        el.setId(props.getProperty(ep + "id", el.getId()));
        el.setComment(props.getProperty(ep + "comment", ""));
        return el;
    }

    private static BlockInstance loadBlockInstance(Properties props, String bp, int indexHint) throws IOException {
        String defId = props.getProperty(bp + "defId", "Bool.And");
        String savedTypeName = props.getProperty(bp + "typeName", "Block");
        BlockDefinition def = BlockCatalog.getById(defId);
        if (def == null) {
            if (defId.startsWith("Macro.User.")) {
                def = new BlockDefinition(defId, "Macro", savedTypeName, savedTypeName, List.of(), List.of(), 4, 2, false, false, 15.0);
            } else {
                throw new IOException("Unknown block definition: " + defId);
            }
        }
        String name = props.getProperty(bp + "name", "Block" + (indexHint + 1));
        int gx = Integer.parseInt(props.getProperty(bp + "gridX", "10"));
        int gy = Integer.parseInt(props.getProperty(bp + "gridY", "10"));
        int tid = Integer.parseInt(props.getProperty(bp + "threadId", "2"));
        int ord = Integer.parseInt(props.getProperty(bp + "order", "10"));

        BlockInstance b = new BlockInstance(def, name, gx, gy, tid, ord);
        b.setId(props.getProperty(bp + "id", b.getId()));
        b.setDefinitionId(defId);
        b.setTypeName(props.getProperty(bp + "typeName", def.getTypeName()));
        b.setHeaderColor(HeaderColor.fromLabel(props.getProperty(bp + "color", "clMaramat")));
        b.setDescription(props.getProperty(bp + "description", ""));

        int propCount = Integer.parseInt(props.getProperty(bp + "propCount", "0"));
        for (int k = 0; k < propCount; k++) {
            String key = props.getProperty(bp + "prop." + k + ".k");
            String val = props.getProperty(bp + "prop." + k + ".v");
            if (key != null && val != null) {
                b.getCustomProperties().put(key, val);
            }
        }

        int inCount = Integer.parseInt(props.getProperty(bp + "inCount", "0"));
        if (inCount > 0) {
            b.getInputs().clear();
            for (int ii = 0; ii < inCount; ii++) {
                String sn = props.getProperty(bp + "in." + ii + ".short", "X");
                String fn = props.getProperty(bp + "in." + ii + ".full", sn);
                DataType dt = DataType.valueOf(props.getProperty(bp + "in." + ii + ".type", "BOOL"));
                String cv = props.getProperty(bp + "in." + ii + ".const", dt.getDefaultConstant());
                PinInstance pin = new PinInstance(sn, fn, dt, true, cv);
                pin.setLadderOperand(props.getProperty(bp + "in." + ii + ".lop", ""));
                pin.setNegated(Boolean.parseBoolean(props.getProperty(bp + "in." + ii + ".negated", "false")));
                b.getInputs().add(pin);
            }
        }

        int outCount = Integer.parseInt(props.getProperty(bp + "outCount", "0"));
        if (outCount > 0) {
            b.getOutputs().clear();
            for (int oi = 0; oi < outCount; oi++) {
                String sn = props.getProperty(bp + "out." + oi + ".short", "Y");
                String fn = props.getProperty(bp + "out." + oi + ".full", sn);
                DataType dt = DataType.valueOf(props.getProperty(bp + "out." + oi + ".type", "BOOL"));
                String cv = props.getProperty(bp + "out." + oi + ".const", dt.getDefaultConstant());
                PinInstance pin = new PinInstance(sn, fn, dt, false, cv);
                pin.setLadderOperand(props.getProperty(bp + "out." + oi + ".lop", ""));
                pin.setNegated(Boolean.parseBoolean(props.getProperty(bp + "out." + oi + ".negated", "false")));
                b.getOutputs().add(pin);
            }
        }
        b.syncSystemCmdVisualPin();
        return b;
    }
}
