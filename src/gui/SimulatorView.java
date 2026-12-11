package gui;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import simulator.memory.DataCache;
import simulator.memory.MemorySystem;
import simulator.memory.MemoryValue;
import simulator.model.Instruction;
import simulator.model.Register;
import simulator.model.SimulationState;

/**
 * The simulation screen. It shows one recorded cycle at a time; the transport bar moves between
 * cycles (first, previous, play, next, final), and the scrubber jumps anywhere. Everything that
 * changed since the previous cycle is highlighted in amber.
 *
 * Tabs: Overview (the cycle's events, queue, CDB, predictor, instruction status, stations and
 * buffers), Timing diagram, Registers, Memory & cache, Program.
 */
public final class SimulatorView extends JPanel {
    private final SimSetup setup;
    private final SimulationRunner.Result result;
    private final List<Snapshot> snaps;
    private final boolean tomasulo;
    private int index;

    private final Timer player;
    private final Ui.Btn playBtn = new Ui.Btn("", Ui.Glyph.PLAY, Ui.Kind.SECONDARY);
    private final Ui.Btn firstBtn = new Ui.Btn("", Ui.Glyph.FIRST, Ui.Kind.SECONDARY);
    private final Ui.Btn prevBtn = new Ui.Btn("", Ui.Glyph.PREV, Ui.Kind.SECONDARY);
    private final Ui.Btn nextBtn = new Ui.Btn("Next cycle", Ui.Glyph.NEXT, Ui.Kind.SECONDARY);
    private final Ui.Btn finalBtn = new Ui.Btn("Show final cycle", Ui.Glyph.LAST, Ui.Kind.PRIMARY);
    private final JLabel cycleLabel = Ui.label("", Theme.sans(Font.BOLD, 30f), Theme.TEXT);
    private final JLabel cycleOf = Ui.label("", Theme.BODY, Theme.MUTED);
    private final Scrubber scrubber = new Scrubber();
    private final JPanel finishBanner = Ui.transparent(new BorderLayout());

    // Overview
    private final JPanel events = Ui.transparent(null);
    private final JPanel queue = Ui.transparent(null);
    private final JPanel cdb = Ui.transparent(null);
    private final PredictorView predictor = new PredictorView();
    private final JPanel predictorStats = Ui.transparent(new GridLayout(1, 4, 8, 0));
    private final JPanel lanes = Ui.transparent(new GridLayout(1, 5, 8, 0));
    private final Ui.Table statusTable = new Ui.Table();
    private final Ui.Table stationTable = new Ui.Table();
    private final Ui.Table loadTable = new Ui.Table();
    private final Ui.Table storeTable = new Ui.Table();
    private final Ui.Table progressTable = new Ui.Table();
    private final TimingDiagram overviewDiagram = new TimingDiagram();

    // Other tabs
    private final TimingDiagram diagram = new TimingDiagram();
    private final Ui.Table intRegs = new Ui.Table();
    private final Ui.Table fpRegs = new Ui.Table();
    private final Ui.Table cacheTable = new Ui.Table();
    private final JPanel cacheStats = Ui.transparent(new GridLayout(1, 4, 10, 0));
    private final Ui.Table memoryTable = new Ui.Table();
    private final JCheckBox nonZeroOnly = new JCheckBox("Only rows that are not all zero", true);
    private final Ui.Table programTable = new Ui.Table();
    private final Ui.Tabs tabs = new Ui.Tabs();

    public SimulatorView(SimSetup setup, SimulationRunner.Result result, Runnable onEdit, Runnable onNew) {
        super(new BorderLayout());
        this.setup = setup;
        this.result = result;
        this.snaps = result.snapshots();
        this.tomasulo = result.mode() == SimSetup.Mode.TOMASULO;
        setBackground(Theme.BG);
        setOpaque(true);

        player = new Timer(700, e -> { if (index < snaps.size() - 1) go(index + 1); else stopPlaying(); });

        add(buildHeader(onEdit, onNew), BorderLayout.NORTH);
        JPanel main = Ui.transparent(new BorderLayout(0, 14));
        main.setBorder(new EmptyBorder(14, 26, 18, 26));
        JPanel banners = Ui.transparent(null);
        banners.setLayout(new BoxLayout(banners, BoxLayout.Y_AXIS));
        if (result.error() != null) {
            JPanel b = Ui.banner("<b>Simulation stopped early.</b> " + esc(result.error())
                    + " The cycles up to that point can still be inspected.", Theme.DANGER);
            b.setAlignmentX(LEFT_ALIGNMENT);
            banners.add(b);
            banners.add(Ui.vgap(10));
        }
        finishBanner.setAlignmentX(LEFT_ALIGNMENT);
        banners.add(finishBanner);
        main.add(banners, BorderLayout.NORTH);

        tabs.addTab("Overview", tomasulo ? buildTomasuloOverview() : buildPipelineOverview());
        tabs.addTab("Timing diagram", buildDiagramTab());
        tabs.addTab("Registers", buildRegistersTab());
        tabs.addTab("Memory & cache", buildMemoryTab());
        tabs.addTab("Program", buildProgramTab());
        main.add(tabs, BorderLayout.CENTER);
        add(main, BorderLayout.CENTER);

        diagram.onCycleClick(this::goToCycle);
        overviewDiagram.onCycleClick(this::goToCycle);
        nonZeroOnly.addActionListener(e -> render());
        bindKeys();
        go(0);
    }

    // =====================================================================================
    //  Header, transport and scrubber
    // =====================================================================================

    private JComponent buildHeader(Runnable onEdit, Runnable onNew) {
        JPanel header = new JPanel(new BorderLayout(20, 0)) {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.SIDEBAR);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(Theme.BORDER);
                g.fillRect(0, getHeight() - 1, getWidth(), 1);
            }
        };
        header.setBorder(new EmptyBorder(14, 22, 12, 26));

        JPanel left = Ui.transparent(new BorderLayout(14, 0));
        Ui.Btn edit = new Ui.Btn("Edit setup", Ui.Glyph.BACK, Ui.Kind.GHOST);
        edit.setToolTipText("Go back to the review screen and change any value");
        edit.addActionListener(e -> { stopPlaying(); onEdit.run(); });
        Ui.Btn fresh = new Ui.Btn("New", Ui.Glyph.PLUS, Ui.Kind.GHOST);
        fresh.setToolTipText("Start a brand-new simulation from the first step");
        fresh.addActionListener(e -> { stopPlaying(); onNew.run(); });
        left.add(Ui.row(2, edit, fresh), BorderLayout.WEST);
        JPanel title = Ui.transparent(new GridLayout(2, 1, 0, 0));
        JPanel t1 = Ui.row(8, Ui.label(tomasulo ? "Tomasulo" : "Regular pipeline", Theme.H2, Theme.TEXT),
                Ui.badge(tomasulo ? "OUT-OF-ORDER" : "IN-ORDER · 5 STAGES", tomasulo ? Theme.ACCENT : Theme.CYAN));
        title.add(t1);
        title.add(Ui.label(setup.sourceName + "  ·  " + setup.program.size() + " instructions  ·  cache "
                + setup.cacheSize + " B / block " + setup.blockSize + " B", Theme.SMALL, Theme.MUTED));
        left.add(title, BorderLayout.CENTER);
        header.add(left, BorderLayout.WEST);

        JPanel transport = Ui.row(6, firstBtn, prevBtn, playBtn, nextBtn, Ui.hgap(6), finalBtn);
        firstBtn.setToolTipText("First cycle (Home)");
        prevBtn.setToolTipText("Previous cycle (←)");
        playBtn.setToolTipText("Play / pause (Space)");
        nextBtn.setToolTipText("Next cycle (→)");
        finalBtn.setToolTipText("Jump to the final cycle and show the complete results (End)");
        nextBtn.setHorizontalTextPosition(SwingConstants.LEFT);
        firstBtn.addActionListener(e -> { stopPlaying(); go(0); });
        prevBtn.addActionListener(e -> { stopPlaying(); go(index - 1); });
        nextBtn.addActionListener(e -> { stopPlaying(); go(index + 1); });
        finalBtn.addActionListener(e -> { stopPlaying(); go(snaps.size() - 1); });
        playBtn.addActionListener(e -> { if (player.isRunning()) stopPlaying(); else startPlaying(); });
        JComboBox<String> speed = Ui.combo(new String[]{"0.5×", "1×", "2×", "4×"});
        speed.setSelectedIndex(1);
        speed.setPreferredSize(new Dimension(88, 38));
        speed.setToolTipText("Playback speed");
        speed.addActionListener(e -> player.setDelay(new int[]{1400, 700, 350, 160}[speed.getSelectedIndex()]));
        transport.add(Ui.hgap(10));
        transport.add(speed);
        JPanel center = Ui.transparent(new GridBagLayout());
        center.add(transport);
        header.add(center, BorderLayout.CENTER);

        JPanel right = Ui.transparent(new BorderLayout());
        JPanel cyc = Ui.transparent(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JLabel word = Ui.label("CYCLE", Theme.TINY_B, Theme.MUTED);
        word.setBorder(new EmptyBorder(14, 0, 0, 0));
        cycleOf.setBorder(new EmptyBorder(12, 0, 0, 0));
        cyc.add(word);
        cyc.add(cycleLabel);
        cyc.add(cycleOf);
        right.add(cyc, BorderLayout.CENTER);
        header.add(right, BorderLayout.EAST);

        JPanel wrap = Ui.transparent(new BorderLayout());
        wrap.add(header, BorderLayout.NORTH);
        JPanel scrub = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.SIDEBAR);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(Theme.BORDER);
                g.fillRect(0, getHeight() - 1, getWidth(), 1);
            }
        };
        scrub.setBorder(new EmptyBorder(6, 26, 8, 26));
        scrub.add(scrubber);
        wrap.add(scrub, BorderLayout.SOUTH);
        return wrap;
    }

    private void startPlaying() {
        if (index >= snaps.size() - 1) go(0);
        player.start();
        playBtn.setIcon(Ui.icon(Ui.Glyph.PAUSE, 14, Theme.TEXT));
    }

    private void stopPlaying() {
        player.stop();
        playBtn.setIcon(Ui.icon(Ui.Glyph.PLAY, 14, Theme.TEXT));
    }

    private void bindKeys() {
        InputMap im = getInputMap(WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = getActionMap();
        bind(im, am, "RIGHT", () -> { stopPlaying(); go(index + 1); });
        bind(im, am, "LEFT", () -> { stopPlaying(); go(index - 1); });
        bind(im, am, "HOME", () -> { stopPlaying(); go(0); });
        bind(im, am, "END", () -> { stopPlaying(); go(snaps.size() - 1); });
        bind(im, am, "SPACE", () -> { if (player.isRunning()) stopPlaying(); else startPlaying(); });
    }

    private void bind(InputMap im, ActionMap am, String key, Runnable r) {
        im.put(KeyStroke.getKeyStroke(key), key);
        am.put(key, new AbstractAction() { public void actionPerformed(ActionEvent e) { if (isShowing()) r.run(); } });
    }

    private void goToCycle(int cycle) {
        stopPlaying();
        for (int i = 0; i < snaps.size(); i++) if (snaps.get(i).cycle == cycle) { go(i); return; }
        go(snaps.size() - 1);
    }

    private void go(int i) {
        index = Math.max(0, Math.min(i, snaps.size() - 1));
        render();
    }

    /** The timeline slider: drag or click to jump; red ticks = mispredictions, teal ticks = cache misses. */
    private final class Scrubber extends JComponent {
        Scrubber() {
            setPreferredSize(new Dimension(400, 30));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Drag to move through the cycles. Red marks: branch mispredictions. Teal marks: cache misses.");
            MouseAdapter m = new MouseAdapter() {
                public void mousePressed(MouseEvent e) { stopPlaying(); seek(e.getX()); }
                public void mouseDragged(MouseEvent e) { seek(e.getX()); }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        private void seek(int x) {
            int n = snaps.size() - 1;
            if (n <= 0) return;
            int w = getWidth() - 20;
            go(Math.round((float) (x - 10) / w * n));
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            int n = Math.max(1, snaps.size() - 1), w = getWidth() - 20, y = getHeight() / 2;
            g.setColor(Theme.BORDER);
            g.fill(new RoundRectangle2D.Double(10, y - 3, w, 6, 6, 6));
            for (int i = 1; i < snaps.size(); i++) {
                Snapshot a = snaps.get(i - 1), b = snaps.get(i);
                int x = 10 + (int) ((double) i / n * w);
                if (b.mispredictions > a.mispredictions) { g.setColor(Theme.DANGER); g.fillRect(x - 1, y - 11, 2, 6); }
                if (b.cacheStats.blockMisses() > a.cacheStats.blockMisses()) { g.setColor(Theme.C_MEM); g.fillRect(x - 1, y + 5, 2, 6); }
            }
            int px = 10 + (int) ((double) index / n * w);
            g.setPaint(new GradientPaint(10, 0, Theme.ACCENT_DARK, Math.max(11, px), 0, Theme.ACCENT));
            g.fill(new RoundRectangle2D.Double(10, y - 3, Math.max(0, px - 10), 6, 6, 6));
            g.setColor(Color.WHITE);
            g.fillOval(px - 8, y - 8, 16, 16);
            g.setColor(Theme.ACCENT);
            g.setStroke(new BasicStroke(3f));
            g.drawOval(px - 6, y - 6, 12, 12);
            g.dispose();
        }
    }

    // =====================================================================================
    //  Layout of the tabs
    // =====================================================================================

    private static GridBagConstraints at(int x, int y, int w, double wx) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x; c.gridy = y; c.gridwidth = w; c.weightx = wx;
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(0, 0, 14, 14);
        return c;
    }

    private static JComponent tableBox(Ui.Table t) {
        JPanel p = Ui.transparent(new BorderLayout());
        p.add(t.getTableHeader(), BorderLayout.NORTH);
        p.add(t, BorderLayout.CENTER);
        return p;
    }

    private static JComponent vstack(Component... cs) {
        JPanel p = Ui.transparent(null);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        for (Component c : cs) { ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT); p.add(c); p.add(Ui.vgap(14)); }
        return p;
    }

    private static JScrollPane pageScroll(JComponent inner) {
        return Ui.page(inner, new Insets(0, 0, 0, 0));
    }

    /** Keeps a list at the top of its card instead of spreading it over the card's height. */
    private static JComponent top(JComponent list) {
        JPanel p = Ui.transparent(new BorderLayout());
        p.add(list, BorderLayout.NORTH);
        return p;
    }

    private JComponent buildTomasuloOverview() {
        JPanel p = Ui.transparent(new GridBagLayout());
        Ui.Card ev = new Ui.Card("What happened this cycle", "Issue, execution, memory and CDB activity");
        ev.content(top(events));
        Ui.Card q = new Ui.Card("Instruction queue", "Fetched, waiting to issue");
        q.content(top(queue));
        Ui.Card bus = new Ui.Card("Common data bus", "One result per cycle · oldest instruction first");
        bus.content(top(cdb));
        Ui.Card pred = predictorCard();
        events.setLayout(new BoxLayout(events, BoxLayout.Y_AXIS));
        queue.setLayout(new BoxLayout(queue, BoxLayout.Y_AXIS));
        cdb.setLayout(new BoxLayout(cdb, BoxLayout.Y_AXIS));

        p.add(ev, at(0, 0, 2, 2));
        p.add(vstack(q, bus), at(2, 0, 1, 1));
        p.add(pred, at(3, 0, 1, 1));

        statusTable.badges(7).mono(2).dimWhen(r -> r[7].equals("FLUSHED"));
        Ui.Card status = new Ui.Card("Instruction status", "Every dynamic instruction: issue, execute and write-result cycles");
        status.content(tableBox(statusTable));
        p.add(status, at(0, 1, 4, 1));

        stationTable.badges(9).mono(3, 4).dimWhen(r -> r[1].equals("0"))
                .accentWhen(r -> r[1].equals("1") ? Theme.ACCENT : null);
        Ui.Card st = new Ui.Card("Reservation stations", "A = FP add/sub · M = FP mul/div · I = integer and branches");
        st.content(tableBox(stationTable));
        p.add(st, at(0, 2, 4, 1));

        // Load: Slot, Busy, Instruction, Address, Value, Q base, Cache, Time, Status, Waiting for
        // Store: Slot, Busy, Instruction, Address, Data, V, Q, Time, Status, Waiting for
        for (Ui.Table t : new Ui.Table[]{loadTable, storeTable}) {
            t.widths(2, 2, 6, 3, 3, 3, 3, 2, 3, 8).badges(8).mono(2).dimWhen(r -> r[1].equals("0")).accentWhen(r -> r[1].equals("1") ? Theme.C_MEM : null);
        }
        Ui.Card lb = new Ui.Card("Load buffers", "Address clashes with older stores are detected at issue");
        lb.content(tableBox(loadTable));
        Ui.Card sb = new Ui.Card("Store buffers", "Stores write the cache in order once their data is ready");
        sb.content(tableBox(storeTable));
        // Full width each (10 columns): side by side, the headers and values were cut off.
        p.add(lb, at(0, 3, 4, 1));
        p.add(sb, at(0, 4, 4, 1));
        return pageScroll(p);
    }

    private JComponent buildPipelineOverview() {
        JPanel p = Ui.transparent(new GridBagLayout());
        Ui.Card ev = new Ui.Card("What happened this cycle", "Every instruction in the pipeline and its stage");
        events.setLayout(new BoxLayout(events, BoxLayout.Y_AXIS));
        ev.content(top(events));
        Ui.Card ln = new Ui.Card("Pipeline stages", "IF → ID → EX → MEM → WB, with forwarding");
        ln.content(lanes);
        p.add(ev, at(0, 0, 1, 1.2));
        p.add(ln, at(1, 0, 2, 2));
        p.add(predictorCard(), at(3, 0, 1, 1));

        Ui.Card td = new Ui.Card("Timing sequence table", "Hover a cell for details · click a cycle number to jump there");
        overviewDiagram.setPreferredSize(new Dimension(400, 380));
        td.content(overviewDiagram);
        p.add(td, at(0, 1, 4, 1));

        progressTable.badges(4).mono(1).dimWhen(r -> r[4].equals("FLUSHED"));
        Ui.Card pr = new Ui.Card("Instruction progress", "Each fetched instruction, its unit, its activity this cycle and notes");
        pr.content(tableBox(progressTable));
        p.add(pr, at(0, 2, 4, 1));
        return pageScroll(p);
    }

    private Ui.Card predictorCard() {
        Ui.Card pred = new Ui.Card("Branch predictor", "2-bit predictor, lecture state diagram (starts at 11)");
        JPanel col = Ui.transparent(new BorderLayout(0, 12));
        col.add(predictor, BorderLayout.CENTER);
        col.add(predictorStats, BorderLayout.SOUTH);
        pred.content(col);
        return pred;
    }

    private JComponent buildDiagramTab() {
        JPanel p = Ui.transparent(new BorderLayout(0, 10));
        p.add(Ui.label(tomasulo
                ? "Each row is one dynamic instruction (loop iterations appear as separate rows). Dotted lines show waiting for operands or for the CDB."
                : "Rows are instructions in fetch order, columns are clock cycles. Stalls are hatched in red; flushed instructions are struck through.",
                Theme.SMALL, Theme.MUTED), BorderLayout.NORTH);
        p.add(diagram, BorderLayout.CENTER);
        return p;
    }

    private JComponent buildRegistersTab() {
        String[] modeNote = {tomasulo ? "Qi = the station that will produce the value (register renaming)" : "Values after write back"};
        JPanel p = Ui.transparent(new GridLayout(1, 2, 16, 0));
        for (Ui.Table t : new Ui.Table[]{intRegs, fpRegs}) {
            t.mono(1).dimWhen(r -> (r[1].equals("0") || r[1].equals("0.00")) && r[2].equals("-"))
                    .accentWhen(r -> !r[2].equals("-") ? Theme.WARN : null);
        }
        Ui.Card ic = new Ui.Card("Integer register file", modeNote[0]);
        ic.setAccent(Theme.C_INT);
        ic.content(tableBox(intRegs));
        Ui.Card fc = new Ui.Card("Floating-point register file", "Decimal values (double precision)");
        fc.setAccent(Theme.ACCENT);
        fc.content(tableBox(fpRegs));
        p.add(ic);
        p.add(fc);
        return pageScroll(p);
    }

    private JComponent buildMemoryTab() {
        JPanel p = Ui.transparent(new GridBagLayout());
        Ui.Card cc = new Ui.Card("Data cache", "Fully associative · LRU · write-through, write-allocate · "
                + (setup.cacheSize / setup.blockSize) + " lines of " + setup.blockSize + " bytes");
        cc.setAccent(Theme.C_MEM);
        cacheTable.mono(4).dimWhen(r -> r[1].equals("0")).widths(2, 2, 2, 3, 16);
        JPanel cache = Ui.transparent(new BorderLayout(0, 14));
        cache.add(cacheStats, BorderLayout.NORTH);
        cache.add(tableBox(cacheTable), BorderLayout.CENTER);
        cc.content(cache);
        Ui.Card mc = new Ui.Card("Main memory", SimSetup.MEMORY_SIZE + " bytes, byte-addressable · values stored as IEEE-754 / two's-complement bytes");
        nonZeroOnly.setOpaque(false);
        nonZeroOnly.setForeground(Theme.MUTED);
        nonZeroOnly.setFont(Theme.SMALL);
        nonZeroOnly.setFocusPainted(false);
        mc.action(nonZeroOnly);
        memoryTable.mono(0, 1, 2).widths(3, 14, 6, 3, 5);
        mc.content(tableBox(memoryTable));
        p.add(cc, at(0, 0, 1, 1));
        p.add(mc, at(0, 1, 1, 1));
        return pageScroll(p);
    }

    private JComponent buildProgramTab() {
        Ui.Card c = new Ui.Card("Program", setup.sourceName + " · instructions active in the viewed cycle are marked");
        programTable.mono(2).accentWhen(r -> r[4].equals("-") ? null : Theme.ACCENT);
        c.content(tableBox(programTable));
        return pageScroll(c);
    }

    // =====================================================================================
    //  Rendering one cycle
    // =====================================================================================

    private void render() {
        Snapshot s = snaps.get(index);
        Snapshot prev = index > 0 ? snaps.get(index - 1) : null;
        Snapshot last = snaps.get(snaps.size() - 1);

        cycleLabel.setText(Integer.toString(s.cycle));
        cycleOf.setText("/ " + last.cycle);
        firstBtn.setEnabled(index > 0);
        prevBtn.setEnabled(index > 0);
        nextBtn.setEnabled(index < snaps.size() - 1);
        finalBtn.setEnabled(index < snaps.size() - 1);
        scrubber.repaint();
        renderFinish(s, last);

        renderEvents(s);
        renderPredictor(s);
        if (tomasulo) {
            renderQueue(s);
            renderCdb(s);
            statusTable.setGrid(statusGrid(s), prev == null ? null : statusGrid(prev));
            stationTable.setGrid(stationGrid(s), prev == null ? null : stationGrid(prev));
            loadTable.setGrid(bufferGrid(s, true), prev == null ? null : bufferGrid(prev, true));
            storeTable.setGrid(bufferGrid(s, false), prev == null ? null : bufferGrid(prev, false));
        } else {
            renderLanes(s);
            progressTable.setGrid(progressGrid(s), prev == null ? null : progressGrid(prev));
            overviewDiagram.setData(s.rows, Math.max(1, last.cycle), s.cycle, false);
        }
        diagram.setData(s.rows, Math.max(1, last.cycle), s.cycle, tomasulo);
        intRegs.setGrid(regGrid(s, true), prev == null ? null : regGrid(prev, true));
        fpRegs.setGrid(regGrid(s, false), prev == null ? null : regGrid(prev, false));
        renderCacheStats(s);
        cacheTable.setGrid(cacheGrid(s), prev == null ? null : cacheGrid(prev));
        Ui.Grid[] mem = memoryGrids(s, prev);
        memoryTable.setGrid(mem[0], mem[1]);
        programTable.setGrid(programGrid(s), null);
        revalidate();
        repaint();
    }

    private void renderFinish(Snapshot s, Snapshot last) {
        finishBanner.removeAll();
        if (index == snaps.size() - 1) {
            Ui.Card card = new Ui.Card(null, null);
            card.setAccent(result.error() == null ? Theme.SUCCESS : Theme.WARN);
            JPanel row = Ui.transparent(new BorderLayout(24, 0));
            JLabel title = Ui.label(result.error() == null ? "Simulation complete" : "Final recorded cycle", Theme.H3,
                    result.error() == null ? Theme.SUCCESS : Theme.WARN);
            title.setIcon(Ui.icon(result.error() == null ? Ui.Glyph.CHECK : Ui.Glyph.X, 16,
                    result.error() == null ? Theme.SUCCESS : Theme.WARN));
            title.setIconTextGap(8);
            row.add(title, BorderLayout.WEST);
            JPanel stats = Ui.transparent(new GridLayout(1, 0, 22, 0));
            DataCache.Statistics cs = s.cacheStats;
            stats.add(Ui.stat("total cycles", Integer.toString(s.cycle), Theme.TEXT));
            stats.add(Ui.stat("instructions done", Integer.toString(s.completed), Theme.TEXT));
            stats.add(Ui.stat("CPI", s.completed == 0 ? "-" : String.format("%.2f", s.cpi()), Theme.ACCENT));
            stats.add(Ui.stat("cache hits / misses", cs.blockHits() + " / " + cs.blockMisses(), Theme.C_MEM));
            stats.add(Ui.stat("hit rate", cs.accesses() == 0 ? "-" : String.format("%.0f%%", cs.hitRate() * 100), Theme.C_MEM));
            stats.add(Ui.stat("mispredictions", Integer.toString(s.mispredictions), s.mispredictions > 0 ? Theme.DANGER : Theme.SUCCESS));
            stats.add(Ui.stat("flushed", Integer.toString(s.flushedInstructions), Theme.MUTED));
            row.add(stats, BorderLayout.CENTER);
            card.content(row);
            finishBanner.add(card);
        }
        finishBanner.revalidate();
    }

    private void renderEvents(Snapshot s) {
        events.removeAll();
        if (s.cycle == 0) {
            events.add(Ui.label("Cycle 0: initial state. Press Next cycle (→) to start.", Theme.BODY, Theme.MUTED));
        } else if (s.events.isEmpty()) {
            events.add(Ui.label("Nothing new this cycle.", Theme.BODY, Theme.MUTED));
        }
        for (String e : s.events) {
            String text = e.replaceFirst("^Cycle \\d+: ", "");
            Color c = eventColor(text);
            JPanel line = Ui.transparent(new BorderLayout(10, 0));
            JLabel d = new JLabel(dot(c));
            d.setVerticalAlignment(SwingConstants.TOP);
            d.setBorder(new EmptyBorder(5, 0, 0, 0));
            line.add(d, BorderLayout.WEST);
            line.add(Ui.text(esc(text), Theme.SMALL, Theme.TEXT), BorderLayout.CENTER);
            line.setBorder(new EmptyBorder(3, 0, 3, 0));
            line.setAlignmentX(LEFT_ALIGNMENT);
            events.add(line);
        }
        events.revalidate();
    }

    private static Color eventColor(String t) {
        String l = t.toLowerCase();
        if (l.contains("mispredict") || l.contains("flush") || l.contains("stall")) return Theme.DANGER;
        if (l.contains("predicted correctly")) return Theme.SUCCESS;
        if (l.startsWith("issued")) return Theme.C_FETCH;
        if (l.startsWith("execution started")) return Theme.C_ADD;
        if (l.startsWith("execution finished")) return Theme.C_INT;
        if (l.startsWith("cdb")) return Theme.C_WB;
        if (l.contains("miss")) return Theme.C_MEM;
        int arrow = t.lastIndexOf('→');
        if (arrow >= 0) return Theme.forStage(t.substring(arrow + 1).trim());
        return Theme.ACCENT;
    }

    private static Icon dot(Color c) {
        return new Icon() {
            public int getIconWidth() { return 9; }
            public int getIconHeight() { return 9; }
            public void paintIcon(Component comp, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                g.setColor(c);
                g.fillOval(x, y, 9, 9);
                g.dispose();
            }
        };
    }

    private void renderQueue(Snapshot s) {
        queue.removeAll();
        SimulationState st = s.tomasulo;
        if (st.instructionQueue().isEmpty()) {
            queue.add(Ui.label("Empty", Theme.BODY, Theme.MUTED));
        }
        for (Instruction in : st.instructionQueue()) {
            JLabel l = Ui.label(in.toString(), Theme.CODE_B, Theme.TEXT);
            l.setIcon(dot(Theme.C_DECODE));
            l.setIconTextGap(10);
            queue.add(l);
        }
        queue.add(Ui.vgap(8));
        int nf = st.nextFetchIndex();
        String next = setup.program.hasInstructionAt(nf) ? "#" + nf + "  " + setup.program.get(nf) : "end of program";
        queue.add(Ui.label("Next fetch: " + next, Theme.SMALL, Theme.MUTED));
        queue.revalidate();
    }

    private void renderCdb(Snapshot s) {
        cdb.removeAll();
        SimulationState.BroadcastView b = s.tomasulo.broadcast();
        if (b == null) {
            cdb.add(Ui.label("Idle", Theme.H3, Theme.DIM));
        } else {
            JLabel l = Ui.label(b.station() + "  →  " + fmt(b.value()), Theme.mono(Font.BOLD, 17f), Theme.C_WB);
            cdb.add(l);
            cdb.add(Ui.label("Result of instruction #" + b.id(), Theme.SMALL, Theme.MUTED));
        }
        long waiting = s.tomasulo.instructions().stream().filter(i -> i.status().equals("WAITING_CDB")).count();
        if (waiting > 0) {
            cdb.add(Ui.vgap(6));
            cdb.add(Ui.label(waiting + " result" + (waiting == 1 ? "" : "s") + " waiting for the bus", Theme.SMALL, Theme.WARN));
        }
        cdb.revalidate();
    }

    private void renderPredictor(Snapshot s) {
        predictor.state = Integer.parseInt(s.predictorBits, 2);
        predictor.repaint();
        predictorStats.removeAll();
        predictorStats.add(Ui.stat("resolved", Integer.toString(s.branchesResolved), Theme.TEXT));
        predictorStats.add(Ui.stat("correct", Integer.toString(s.correctPredictions), Theme.SUCCESS));
        predictorStats.add(Ui.stat("wrong", Integer.toString(s.mispredictions), s.mispredictions > 0 ? Theme.DANGER : Theme.TEXT));
        predictorStats.add(Ui.stat("flushed", Integer.toString(s.flushedInstructions), Theme.MUTED));
        predictorStats.revalidate();
    }

    private void renderLanes(Snapshot s) {
        lanes.removeAll();
        Color[] colors = {Theme.C_FETCH, Theme.C_DECODE, Theme.C_INT, Theme.C_MEM, Theme.C_WB};
        int i = 0;
        for (Map.Entry<String, List<String>> e : s.lanes.entrySet()) {
            Color c = colors[i++];
            JPanel lane = new JPanel(new BorderLayout(0, 8)) {
                @Override protected void paintComponent(Graphics g0) {
                    Graphics2D g = (Graphics2D) g0.create();
                    Theme.smooth(g);
                    g.setColor(Theme.alpha(c, 22));
                    g.fill(new RoundRectangle2D.Double(0, 0, getWidth() - 1, getHeight() - 1, 12, 12));
                    g.setColor(Theme.alpha(c, 90));
                    g.draw(new RoundRectangle2D.Double(0, 0, getWidth() - 1, getHeight() - 1, 12, 12));
                    g.dispose();
                }
            };
            lane.setOpaque(false);
            lane.setBorder(new EmptyBorder(10, 10, 10, 10));
            lane.add(Ui.label(e.getKey(), Theme.H3, c), BorderLayout.NORTH);
            JPanel items = Ui.transparent(null);
            items.setLayout(new BoxLayout(items, BoxLayout.Y_AXIS));
            if (e.getValue().isEmpty()) items.add(Ui.label("empty", Theme.SMALL, Theme.DIM));
            for (String text : e.getValue()) {
                JEditorPane t = Ui.text(esc(text), Theme.CODE_S, Theme.TEXT);
                t.setAlignmentX(LEFT_ALIGNMENT);
                items.add(t);
                items.add(Ui.vgap(4));
            }
            lane.add(items, BorderLayout.CENTER);
            lane.setPreferredSize(new Dimension(120, 120));
            lanes.add(lane);
        }
        lanes.revalidate();
    }

    private void renderCacheStats(Snapshot s) {
        cacheStats.removeAll();
        DataCache.Statistics st = s.cacheStats;
        cacheStats.add(Ui.stat("accesses", Long.toString(st.accesses()), Theme.TEXT));
        cacheStats.add(Ui.stat("block hits", Long.toString(st.blockHits()), Theme.SUCCESS));
        cacheStats.add(Ui.stat("block misses", Long.toString(st.blockMisses()), Theme.DANGER));
        cacheStats.add(Ui.stat("hit rate", st.accesses() == 0 ? "-" : String.format("%.0f%%", st.hitRate() * 100), Theme.C_MEM));
        cacheStats.revalidate();
    }

    // =====================================================================================
    //  Table contents
    // =====================================================================================

    private static String t(long cycle) { return cycle <= 0 ? "-" : Long.toString(cycle); }

    static String fmt(MemoryValue v) {
        if (v == null) return "-";
        return v.registerType() == Register.Type.INTEGER ? Long.toString(v.asLong()) : Ui.num(v.asDouble());
    }

    private static String val(SimulationState.OperandView o) {
        return o == null || o.producerId() != null ? "-" : fmt(o.value());
    }

    private static String tag(SimulationState.OperandView o) {
        return o == null || o.tag() == null ? "-" : o.tag();
    }

    private Ui.Grid statusGrid(Snapshot s) {
        Ui.Grid g = Ui.Grid.of("ID", "RS", "Instruction", "Issue", "EX start", "EX end", "Write result", "Status");
        for (SimulationState.InstructionView v : s.tomasulo.instructions()) {
            g.add("#" + v.id(), v.station(), v.instruction(), t(v.issueCycle()), t(v.executionStart()), t(v.executionEnd()),
                    t(v.writeResultCycle()), v.status());
        }
        return g;
    }

    private Ui.Grid stationGrid(Snapshot s) {
        Ui.Grid g = Ui.Grid.of("RS", "Busy", "Op", "Vj", "Vk", "Qj", "Qk", "Time", "Instr", "Status");
        for (SimulationState.StationView r : s.tomasulo.stations()) {
            boolean free = r.status().equals("FREE");
            g.add(r.name(), free ? 0 : 1, r.instruction() == null ? "-" : r.instruction().getMnemonic(),
                    val(r.first()), val(r.second()), tag(r.first()), tag(r.second()),
                    free ? "-" : r.remainingCycles(), r.instructionId() == null ? "-" : "#" + r.instructionId(), r.status());
        }
        return g;
    }

    private Ui.Grid bufferGrid(Snapshot s, boolean load) {
        if (!load) return storeBufferGrid(s);
        Ui.Grid g = Ui.Grid.of("Slot", "Busy", "Instruction", "Address", "Value", "Q base", "Cache", "Time", "Status", "Waiting for");
        int count = load ? setup.loadBuffers : setup.storeBuffers;
        List<MemorySystem.BufferEntry> entries = load ? s.tomasulo.loadBuffers() : s.tomasulo.storeBuffers();
        for (int i = 1; i <= count; i++) {
            String slot = (load ? "L" : "S") + i;
            MemorySystem.BufferEntry b = entries.stream().filter(e -> e.slot().equals(slot)).findFirst().orElse(null);
            if (b == null) {
                g.add(slot, 0, "-", "-", "-", "-", "-", "-", "FREE", "-");
                continue;
            }
            SimulationState.MemoryDependencyView d = s.tomasulo.memoryDependencies().stream()
                    .filter(e -> e.id() == b.sequence()).findFirst().orElse(null);
            String data = load ? fmt(b.loadResult()) : b.storeValue() != null ? fmt(b.storeValue()) : d == null ? "-" : val(d.storeData());
            String cache = b.timing() == null ? "-" : b.timing().isHit() ? "HIT" : "MISS";
            String status = "BUSY";
            g.add(slot, 1, b.instruction(), b.address() == null ? "-" : b.address(), data,
                    d == null ? "-" : tag(d.base()), load ? cache : d == null ? "-" : tag(d.storeData()),
                    b.state() == MemorySystem.State.EXECUTING ? b.remainingCycles() : "-",
                    status, b.waitingReason() == null || b.waitingReason().isEmpty() ? "-" : b.waitingReason());
        }
        return g;
    }

    /**
     * Store buffers, laid out like the lecture tables: Data = the register being stored,
     * V = its value (once known), Q = the station that will produce it (while it is not known yet).
     */
    private Ui.Grid storeBufferGrid(Snapshot s) {
        Ui.Grid g = Ui.Grid.of("Slot", "Busy", "Instruction", "Address", "Data", "V", "Q", "Time", "Status", "Waiting for");
        List<MemorySystem.BufferEntry> entries = s.tomasulo.storeBuffers();
        for (int i = 1; i <= setup.storeBuffers; i++) {
            String slot = "S" + i;
            MemorySystem.BufferEntry b = entries.stream().filter(e -> e.slot().equals(slot)).findFirst().orElse(null);
            if (b == null) {
                g.add(slot, 0, "-", "-", "-", "-", "-", "-", "FREE", "-");
                continue;
            }
            SimulationState.MemoryDependencyView d = s.tomasulo.memoryDependencies().stream()
                    .filter(e -> e.id() == b.sequence()).findFirst().orElse(null);
            String v = b.storeValue() != null ? fmt(b.storeValue()) : d == null ? "-" : val(d.storeData());
            String q = b.storeValue() != null || d == null ? "-" : tag(d.storeData());
            g.add(slot, 1, b.instruction(), b.address() == null ? "-" : b.address(),
                    b.instruction().getStoreValueRegister(), v, q,
                    b.state() == MemorySystem.State.EXECUTING ? b.remainingCycles() : "-",
                    "BUSY", b.waitingReason() == null || b.waitingReason().isEmpty() ? "-" : b.waitingReason());
        }
        return g;
    }

    private Ui.Grid progressGrid(Snapshot s) {
        Ui.Grid g = Ui.Grid.of("#", "Instruction", "Unit", "This cycle", "Status", "Note");
        for (Snapshot.Row r : s.rows) {
            String now = s.cycle > 0 ? r.cells().apply(s.cycle) : null;
            g.add(r.id(), r.instruction(), r.unit(), now == null ? "-" : now, r.status(), r.note().isEmpty() ? "-" : r.note());
        }
        return g;
    }

    private Ui.Grid regGrid(Snapshot s, boolean integer) {
        Ui.Grid g = Ui.Grid.of("Register", "Value", tomasulo ? "Qi" : "Pending");
        for (int i = 0; i < 32; i++) {
            String q = integer ? s.intQi[i] : s.fpQi[i];
            g.add((integer ? "R" : "F") + i, integer ? Long.toString(s.intValues[i]) : Ui.num(s.fpValues[i]), q == null ? "-" : q);
        }
        return g;
    }

    private Ui.Grid cacheGrid(Snapshot s) {
        Ui.Grid g = Ui.Grid.of("Line", "Valid", "Block", "Addresses", "Bytes (hex)");
        int lines = setup.cacheSize / setup.blockSize;
        HexFormat hex = HexFormat.ofDelimiter(" ").withUpperCase();
        for (int i = 0; i < lines; i++) {
            if (i < s.cacheLines.size()) {
                DataCache.CacheLine l = s.cacheLines.get(i);
                byte[] b = new byte[l.bytes().size()];
                for (int k = 0; k < b.length; k++) b[k] = l.bytes().get(k).byteValue();
                g.add("L" + i, 1, l.blockNumber(), l.startAddress() + "–" + (l.startAddress() + b.length - 1), hex.formatHex(b));
            } else {
                g.add("L" + i, 0, "-", "-", "Empty");
            }
        }
        return g;
    }

    /** Memory as rows of 8 bytes, with the double and integer reading of each row. Changed rows are amber. */
    private Ui.Grid[] memoryGrids(Snapshot s, Snapshot prev) {
        Ui.Grid g = Ui.Grid.of("Addresses", "Bytes (binary)", "Bytes (hex)", "As double", "As integer");
        HexFormat hex = HexFormat.ofDelimiter(" ").withUpperCase();
        List<Integer> changedRows = new ArrayList<>();
        for (int a = 0; a + 8 <= s.memory.length; a += 8) {
            boolean zero = true, changed = false;
            for (int k = 0; k < 8; k++) {
                if (s.memory[a + k] != 0) zero = false;
                if (prev != null && prev.memory[a + k] != s.memory[a + k]) changed = true;
            }
            if (zero && !changed && nonZeroOnly.isSelected()) continue;
            byte[] row = java.util.Arrays.copyOfRange(s.memory, a, a + 8);
            long bits = 0;
            for (byte b : row) bits = (bits << 8) | (b & 0xFF);
            g.add(String.format("%4d–%-4d", a, a + 7), SetupWizard.binary(row), hex.formatHex(row), Ui.num(Double.longBitsToDouble(bits)), Long.toString(bits));
            if (changed) changedRows.add(g.rows().size() - 1);
        }
        // Mark changed rows: the "previous" grid is a copy in which exactly those rows differ.
        Ui.Grid before = Ui.Grid.of(g.columns());
        for (int r = 0; r < g.rows().size(); r++) {
            String[] cells = g.rows().get(r).clone();
            if (changedRows.contains(r)) for (int c = 0; c < cells.length; c++) cells[c] = cells[c] + "\u0000";
            before.rows().add(cells);
        }
        return new Ui.Grid[]{g, before};
    }

    private Ui.Grid programGrid(Snapshot s) {
        Ui.Grid g = Ui.Grid.of("#", "Label", "Instruction", "Latency", "Active this cycle");
        for (Instruction in : setup.program.getInstructions()) {
            List<String> active = new ArrayList<>();
            if (s.cycle > 0) {
                for (Snapshot.Row r : s.rows) {
                    String c = r.cells().apply(s.cycle);
                    if (c != null && r.instruction().equals(in.toString())) active.add(r.id() + " " + (c.startsWith("~") ? "waiting" : c));
                }
            }
            List<String> labels = setup.program.getLabelsAt(in.getIndex());
            g.add(in.getIndex(), labels.isEmpty() ? "-" : String.join(", ", labels) + ":", in,
                    setup.latencies.get(in.getOpcode()) + " cyc", active.isEmpty() ? "-" : String.join("   ", active));
        }
        return g;
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // =====================================================================================
    //  2-bit predictor state diagram
    // =====================================================================================

    private static final class PredictorView extends JComponent {
        int state = 3;
        PredictorView() { setPreferredSize(new Dimension(260, 96)); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            String[] bits = {"00", "01", "10", "11"};
            String[] names = {"Strong NT", "Weak NT", "Weak T", "Strong T"};
            int gap = 8, w = (getWidth() - gap * 3) / 4, h = 58, y = 6;
            for (int i = 0; i < 4; i++) {
                int x = i * (w + gap);
                boolean on = i == state;
                Color c = i >= 2 ? Theme.SUCCESS : Theme.C_FETCH;
                RoundRectangle2D r = new RoundRectangle2D.Double(x, y, w, h, 12, 12);
                if (on) {
                    g.setPaint(new GradientPaint(0, y, Theme.mix(c, Color.WHITE, 0.15), 0, y + h, Theme.mix(c, Theme.BG, 0.25)));
                    g.fill(r);
                } else {
                    g.setColor(Theme.alpha(c, 18));
                    g.fill(r);
                    g.setColor(Theme.alpha(c, 70));
                    g.draw(r);
                }
                g.setFont(Theme.mono(Font.BOLD, 18f));
                FontMetrics fm = g.getFontMetrics();
                g.setColor(on ? Theme.BG : Theme.mix(c, Theme.TEXT, 0.4));
                g.drawString(bits[i], x + (w - fm.stringWidth(bits[i])) / 2, y + 28);
                g.setFont(Theme.sans(Font.BOLD, 9.5f));
                fm = g.getFontMetrics();
                g.drawString(names[i], x + (w - fm.stringWidth(names[i])) / 2, y + 46);
            }
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            String p = "Next prediction: " + (state >= 2 ? "TAKEN" : "NOT TAKEN");
            g.drawString(p, 0, y + h + 22);
            g.dispose();
        }
    }
}
