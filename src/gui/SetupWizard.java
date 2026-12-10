package gui;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.*;
import simulator.memory.MemoryValue;
import simulator.model.Opcode;
import simulator.model.Program;
import simulator.model.Register;
import simulator.parser.InstructionParser;

/**
 * The setup wizard: it asks, one step at a time, for every value the simulator needs and that
 * the code does not fix. It will not move on while a value is missing or invalid, and ends with
 * a review screen where every value can be checked (and edited) before the simulation starts.
 *
 * Steps: Architecture -> Program -> Latencies -> Stations and buffers (Tomasulo only) -> Cache ->
 * Registers -> Memory -> Review.
 */
public final class SetupWizard extends JPanel {

    /** One page of the wizard. */
    private abstract class Step {
        final String title, subtitle;
        final JPanel view = Ui.transparent(new BorderLayout());
        Step(String title, String subtitle) { this.title = title; this.subtitle = subtitle; }
        boolean applies() { return true; }
        /** Called every time the step is shown, to refresh it from the setup. */
        void enter() {}
        /** The values still missing or invalid; empty when the step is complete. */
        abstract List<String> problems();
        /** Shows every error message and focuses the first invalid field. */
        void reveal() {}
        /** Copies the entered values into the setup (only called when there are no problems). */
        void save() {}
    }

    private final SimSetup setup = new SimSetup();
    private final List<Step> steps = new ArrayList<>();
    private int index;
    private final Consumer<SimSetup> onStart;

    private final JPanel stepList = Ui.transparent(null);
    private final JLabel stepCounter = Ui.label("", Theme.SMALL_B, Theme.ACCENT);
    private final JLabel stepTitle = Ui.label("", Theme.H1, Theme.TEXT);
    private final JLabel stepSubtitle = Ui.label("", Theme.BODY, Theme.MUTED);
    private final JPanel content = Ui.transparent(new BorderLayout());
    private final JLabel footerStatus = Ui.label(" ", Theme.SMALL, Theme.MUTED);
    private final Ui.Btn back = new Ui.Btn("Back", Ui.Glyph.BACK, Ui.Kind.SECONDARY);
    private final Ui.Btn next = new Ui.Btn("Continue", Ui.Kind.PRIMARY);

    public SetupWizard(Consumer<SimSetup> onStart) {
        super(new BorderLayout());
        this.onStart = onStart;
        setBackground(Theme.BG);
        setOpaque(true);

        steps.add(new ArchitectureStep());
        steps.add(new ProgramStep());
        steps.add(new LatencyStep());
        steps.add(new HardwareStep());
        steps.add(new CacheStep());
        steps.add(new RegistersStep());
        steps.add(new MemoryStep());
        steps.add(new ReviewStep());

        add(buildSidebar(), BorderLayout.WEST);
        add(buildMain(), BorderLayout.CENTER);
        show(0);
    }

    // =====================================================================================
    //  Frame: sidebar with the steps, header, content, footer
    // =====================================================================================

    private JComponent buildSidebar() {
        JPanel side = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.SIDEBAR);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(Theme.BORDER);
                g.fillRect(getWidth() - 1, 0, 1, getHeight());
            }
        };
        side.setPreferredSize(new Dimension(290, 10));
        side.setBorder(new EmptyBorder(26, 22, 22, 22));

        JPanel brand = Ui.transparent(new BorderLayout(12, 0));
        brand.add(new JLabel(new Icon() {
            public int getIconWidth() { return 42; }
            public int getIconHeight() { return 42; }
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                g.setPaint(new GradientPaint(x, y, Theme.ACCENT, x + 42, y + 42, Theme.CYAN));
                g.fill(new RoundRectangle2D.Double(x, y, 42, 42, 13, 13));
                Ui.icon(Ui.Glyph.CHIP, 24, Color.WHITE).paintIcon(c, g, x + 9, y + 9);
                g.dispose();
            }
        }), BorderLayout.WEST);
        JPanel names = Ui.transparent(new GridLayout(2, 1));
        names.add(Ui.label("Tomasulo Studio", Theme.sans(Font.BOLD, 17f), Theme.TEXT));
        names.add(Ui.label("CSEN 702 · Microprocessors", Theme.SMALL, Theme.MUTED));
        brand.add(names, BorderLayout.CENTER);
        side.add(brand, BorderLayout.NORTH);

        stepList.setLayout(new BoxLayout(stepList, BoxLayout.Y_AXIS));
        stepList.setBorder(new EmptyBorder(30, 0, 0, 0));
        side.add(stepList, BorderLayout.CENTER);

        JPanel tip = Ui.transparent(new BorderLayout());
        tip.add(Ui.text("Every value must be entered before you can continue. "
                + "You will see all of them again on the review screen.<br><br>Tip: <b>Ctrl+Enter</b> continues.", Theme.SMALL, Theme.DIM));
        side.add(tip, BorderLayout.SOUTH);
        return side;
    }

    private JComponent buildMain() {
        JPanel main = Ui.transparent(new BorderLayout());
        main.setBorder(new EmptyBorder(28, 40, 20, 40));

        JPanel header = Ui.transparent(new BorderLayout(0, 4));
        header.add(stepCounter, BorderLayout.NORTH);
        header.add(stepTitle, BorderLayout.CENTER);
        header.add(stepSubtitle, BorderLayout.SOUTH);
        header.setBorder(new EmptyBorder(0, 0, 22, 0));
        main.add(header, BorderLayout.NORTH);
        main.add(content, BorderLayout.CENTER);

        JPanel footer = Ui.transparent(new BorderLayout(16, 0));
        footer.setBorder(new EmptyBorder(18, 0, 0, 0));
        JPanel left = Ui.row(0, back);
        footer.add(left, BorderLayout.WEST);
        footerStatus.setHorizontalAlignment(SwingConstants.RIGHT);
        footer.add(footerStatus, BorderLayout.CENTER);
        footer.add(next, BorderLayout.EAST);
        JPanel footerWrap = Ui.transparent(new BorderLayout());
        footerWrap.add(Ui.divider(), BorderLayout.NORTH);
        footerWrap.add(footer, BorderLayout.CENTER);
        main.add(footerWrap, BorderLayout.SOUTH);

        next.setHorizontalTextPosition(SwingConstants.LEFT);
        next.setIcon(Ui.icon(Ui.Glyph.NEXT, 12, Color.WHITE));
        next.setIconTextGap(10);
        back.addActionListener(e -> goBack());
        next.addActionListener(e -> goNext());

        // Enter moves on, like a classic wizard (except inside the code editor).
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ctrl ENTER"), "next");
        getActionMap().put("next", new AbstractAction() {
            public void actionPerformed(ActionEvent e) { if (isShowing()) goNext(); }
        });
        return main;
    }

    private List<Step> active() {
        return steps.stream().filter(Step::applies).toList();
    }

    private void show(int i) {
        List<Step> list = active();
        index = Math.max(0, Math.min(i, list.size() - 1));
        Step step = list.get(index);
        step.enter();
        stepCounter.setText(("Step " + (index + 1) + " of " + list.size()).toUpperCase());
        stepTitle.setText(step.title);
        stepSubtitle.setText(step.subtitle);
        content.removeAll();
        content.add(step.view, BorderLayout.CENTER);
        content.revalidate();
        content.repaint();
        back.setVisible(index > 0);
        boolean last = index == list.size() - 1;
        next.setText(last ? "Start simulation" : index == list.size() - 2 ? "Review" : "Continue");
        next.setIcon(Ui.icon(last ? Ui.Glyph.PLAY : Ui.Glyph.NEXT, 12, Color.WHITE));
        refreshStatus();
        rebuildStepList();
    }

    /** Footer text: how many values are still needed on this step. */
    private void refreshStatus() {
        List<Step> list = active();
        if (index >= list.size()) return;
        List<String> p = list.get(index).problems();
        stepCounter.setText(("Step " + (index + 1) + " of " + list.size()).toUpperCase());
        if (p.isEmpty()) {
            footerStatus.setForeground(Theme.SUCCESS);
            footerStatus.setIcon(Ui.icon(Ui.Glyph.CHECK, 13, Theme.SUCCESS));
            footerStatus.setText(index == list.size() - 1 ? "Everything is set — ready to simulate" : "This step is complete");
        } else {
            footerStatus.setForeground(Theme.WARN);
            footerStatus.setIcon(null);
            footerStatus.setText(p.size() == 1 ? p.get(0) : p.size() + " values still need attention");
        }
        rebuildStepList();
    }

    private void goBack() { if (index > 0) show(index - 1); }

    private void goNext() {
        List<Step> list = active();
        Step step = list.get(index);
        List<String> p = step.problems();
        if (!p.isEmpty()) {
            step.reveal();
            refreshStatus();
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        step.save();
        if (index == list.size() - 1) onStart.accept(setup);
        else show(index + 1);
    }

    /** Jump to a step from the sidebar or the review screen; only if every step before it is complete. */
    private void jumpTo(Step target) {
        List<Step> list = active();
        int t = list.indexOf(target);
        if (t < 0) return;
        if (t > index) {
            for (int i = index; i < t; i++) {
                Step s = list.get(i);
                if (!s.problems().isEmpty()) { show(i); s.reveal(); refreshStatus(); return; }
                s.save();
            }
        } else {
            Step cur = list.get(index);
            if (cur.problems().isEmpty()) cur.save();
        }
        show(t);
    }

    private void rebuildStepList() {
        stepList.removeAll();
        List<Step> list = active();
        for (int i = 0; i < list.size(); i++) {
            Step s = list.get(i);
            stepList.add(new StepItem(i + 1, s, i == index, i < index));
            stepList.add(Ui.vgap(4));
        }
        stepList.revalidate();
        stepList.repaint();
    }

    /** One entry of the sidebar step list. */
    private final class StepItem extends JComponent {
        private final int number;
        private final Step step;
        private final boolean current, done;
        private boolean hover;

        StepItem(int number, Step step, boolean current, boolean done) {
            this.number = number;
            this.step = step;
            this.current = current;
            this.done = done;
            setPreferredSize(new Dimension(240, 46));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
            setAlignmentX(LEFT_ALIGNMENT);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                public void mouseClicked(MouseEvent e) { jumpTo(step); }
            });
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            if (current || hover) {
                g.setColor(current ? Theme.alpha(Theme.ACCENT, 38) : Theme.alpha(Theme.CARD_HI, 200));
                g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 12, 12));
            }
            int d = 26, cx = 10, cy = (getHeight() - d) / 2;
            if (done) {
                g.setColor(Theme.alpha(Theme.SUCCESS, 50));
                g.fillOval(cx, cy, d, d);
                Ui.icon(Ui.Glyph.CHECK, 14, Theme.SUCCESS).paintIcon(this, g, cx + 6, cy + 6);
            } else if (current) {
                g.setPaint(new GradientPaint(cx, cy, Theme.ACCENT, cx + d, cy + d, Theme.ACCENT_DARK));
                g.fillOval(cx, cy, d, d);
                g.setColor(Color.WHITE);
            } else {
                g.setColor(Theme.BORDER_HI);
                g.drawOval(cx, cy, d - 1, d - 1);
                g.setColor(Theme.MUTED);
            }
            if (!done) {
                g.setFont(Theme.SMALL_B);
                FontMetrics fm = g.getFontMetrics();
                String t = Integer.toString(number);
                g.drawString(t, cx + (d - fm.stringWidth(t)) / 2, cy + (d + fm.getAscent()) / 2 - 2);
            }
            g.setFont(current ? Theme.BODY_B : Theme.BODY);
            g.setColor(current ? Color.WHITE : done ? Theme.TEXT : Theme.MUTED);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(shortTitle(step.title), cx + d + 14, (getHeight() + fm.getAscent()) / 2 - 2);
            g.dispose();
        }
    }

    private static String shortTitle(String t) {
        int i = t.indexOf(':');
        return i > 0 ? t.substring(0, i) : t;
    }

    // =====================================================================================
    //  Shared helpers for steps
    // =====================================================================================

    private static JPanel grid(int cols, int hgap, int vgap) {
        return Ui.transparent(new GridLayout(0, cols, hgap, vgap));
    }

    /** Puts content at the top of a scrollable page. */
    private static JScrollPane page(JComponent inner) {
        return Ui.page(inner, new Insets(2, 2, 10, 14));
    }

    private static List<String> problemsOf(List<Ui.Input> inputs) {
        List<String> p = new ArrayList<>();
        for (Ui.Input in : inputs) if (!in.isValidValue()) p.add(in.problem());
        return p;
    }

    private static void revealAll(List<Ui.Input> inputs) {
        boolean focused = false;
        for (Ui.Input in : inputs) {
            in.reveal();
            if (!focused && !in.isValidValue()) {
                in.field.requestFocusInWindow();
                in.scrollRectToVisible(new Rectangle(0, 0, in.getWidth(), in.getHeight()));
                focused = true;
            }
        }
    }

    private static Integer parse(Ui.Input in) { return Integer.parseInt(in.text()); }

    private static String str(Integer v) { return v == null ? "" : v.toString(); }

    // =====================================================================================
    //  Step 1: architecture
    // =====================================================================================

    private final class ArchitectureStep extends Step {
        private final JComboBox<Object> combo;
        private final ModeCard tomasuloCard, pipelineCard;
        private final JLabel error = Ui.label(" ", Theme.SMALL, Theme.DANGER);

        ArchitectureStep() {
            super("Architecture", "Choose which processor model will run your program. Only one architecture is active at a time.");
            combo = Ui.combo(new Object[]{"Select an architecture…", SimSetup.Mode.TOMASULO, SimSetup.Mode.PIPELINE});
            combo.setPreferredSize(new Dimension(460, 46));
            combo.addActionListener(e -> { error.setText(" "); updateCards(); refreshStatus(); });

            tomasuloCard = new ModeCard(SimSetup.Mode.TOMASULO, "Out-of-order execution with register renaming",
                    new String[]{"Reservation stations (FP add, FP mul/div, integer) and load/store buffers",
                            "Common data bus with one result per cycle",
                            "Address-clash detection between loads and stores",
                            "2-bit branch predictor (starts at 11) with flushing of wrong-path instructions"});
            pipelineCard = new ModeCard(SimSetup.Mode.PIPELINE, "Classic in-order IF → ID → EX → MEM → WB",
                    new String[]{"Forwarding, with every FP unit pipelined (including DIV.D)",
                            "Stalls drawn in the timing sequence table, like Tutorial 2",
                            "Structural hazards handled by dedicated detection hardware",
                            "Same 2-bit predictor, data cache and memory as Tomasulo"});

            JPanel col = Ui.transparent(null);
            col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
            JLabel q = Ui.label("Which architecture do you want to simulate?", Theme.H3, Theme.TEXT);
            q.setAlignmentX(LEFT_ALIGNMENT);
            col.add(q);
            col.add(Ui.vgap(10));
            JPanel comboRow = Ui.row(0, combo);
            comboRow.setAlignmentX(LEFT_ALIGNMENT);
            col.add(comboRow);
            error.setAlignmentX(LEFT_ALIGNMENT);
            col.add(Ui.vgap(4));
            col.add(error);
            col.add(Ui.vgap(18));
            JPanel cards = grid(2, 18, 0);
            cards.add(tomasuloCard);
            cards.add(pipelineCard);
            cards.setAlignmentX(LEFT_ALIGNMENT);
            col.add(cards);
            view.add(page(col));
            updateCards();
        }

        private void updateCards() {
            Object sel = combo.getSelectedItem();
            tomasuloCard.setSelected(sel == SimSetup.Mode.TOMASULO);
            pipelineCard.setSelected(sel == SimSetup.Mode.PIPELINE);
        }

        @Override List<String> problems() {
            return combo.getSelectedItem() instanceof SimSetup.Mode ? List.of() : List.of("Choose an architecture to continue");
        }

        @Override void reveal() { error.setText("Please choose an architecture from the list."); combo.requestFocusInWindow(); }

        @Override void save() { setup.mode = (SimSetup.Mode) combo.getSelectedItem(); }

        /** Description of one architecture; clicking it also selects it in the dropdown. */
        private final class ModeCard extends Ui.Card {
            private boolean selected;
            ModeCard(SimSetup.Mode mode, String tagline, String[] points) {
                super(null, null);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                JPanel col = Ui.transparent(null);
                col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
                JLabel t = Ui.label(mode == SimSetup.Mode.TOMASULO ? "Tomasulo" : "Regular pipeline", Theme.H2, Theme.TEXT);
                col.add(t);
                col.add(Ui.vgap(2));
                col.add(Ui.label(tagline, Theme.SMALL, Theme.MUTED));
                col.add(Ui.vgap(14));
                for (String p : points) {
                    JLabel l = Ui.wrap(p, Theme.SMALL, Theme.TEXT, 300);
                    l.setIcon(Ui.icon(Ui.Glyph.CHECK, 13, mode == SimSetup.Mode.TOMASULO ? Theme.ACCENT : Theme.CYAN));
                    l.setIconTextGap(9);
                    l.setVerticalTextPosition(SwingConstants.TOP);
                    col.add(l);
                    col.add(Ui.vgap(8));
                }
                content(col);
                setAccent(mode == SimSetup.Mode.TOMASULO ? Theme.ACCENT : Theme.CYAN);
                addMouseListener(new MouseAdapter() {
                    public void mouseClicked(MouseEvent e) { combo.setSelectedItem(mode); }
                });
            }
            void setSelected(boolean s) { selected = s; setFill(s ? Theme.CARD_HI : Theme.CARD); repaint(); }
            @Override protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                if (selected) {
                    Graphics2D g = (Graphics2D) g0.create();
                    Theme.smooth(g);
                    g.setColor(Theme.ACCENT);
                    g.setStroke(new BasicStroke(2f));
                    g.draw(new RoundRectangle2D.Double(1, 1, getWidth() - 2, getHeight() - 2, 16, 16));
                    g.dispose();
                }
            }
        }
    }

    // =====================================================================================
    //  Step 2: program
    // =====================================================================================

    private static final String COURSE_EXAMPLE = """
            ADDI R1, R0, #0
            ADDI R2, R0, #32
            LOOP:
            L.D F0, 0(R1)
            MUL.D F2, F0, F4
            ADD.D F2, F2, F6
            S.D F2, 0(R1)
            ADDI R1, R1, #8
            BNE R1, R2, LOOP
            """;

    private final class ProgramStep extends Step {
        private final JTextPane editor = new JTextPane() {
            @Override public boolean getScrollableTracksViewportWidth() {
                return getParent() == null || getUI().getPreferredSize(this).width <= getParent().getSize().width;
            }
        };
        private final JPanel result = Ui.transparent(new BorderLayout());
        private final JLabel fileName = Ui.label("untitled.txt", Theme.SMALL_B, Theme.MUTED);
        private final Timer debounce;
        private Program parsed;
        private List<String> errors = List.of();
        private boolean highlighting;

        ProgramStep() {
            super("Program", "Load a MIPS assembly file (format of Lectures 1–3) or type the code. It is checked as you type.");
            editor.setFont(Theme.CODE);
            editor.setBackground(Theme.INPUT);
            editor.setForeground(Theme.TEXT);
            editor.setCaretColor(Theme.TEXT);
            editor.setSelectionColor(Theme.ACCENT_DARK);
            editor.setBorder(new EmptyBorder(10, 12, 10, 12));
            debounce = new Timer(220, e -> reparse());
            debounce.setRepeats(false);
            editor.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { if (!highlighting) debounce.restart(); }
                public void removeUpdate(DocumentEvent e) { if (!highlighting) debounce.restart(); }
                public void changedUpdate(DocumentEvent e) { }
            });

            Ui.Btn open = new Ui.Btn("Open file…", Ui.Glyph.FILE, Ui.Kind.SECONDARY);
            Ui.Btn example = new Ui.Btn("Course example", Ui.Glyph.BOLT, Ui.Kind.SECONDARY);
            Ui.Btn clear = new Ui.Btn("Clear", Ui.Glyph.TRASH, Ui.Kind.GHOST);
            open.addActionListener(e -> openFile());
            example.addActionListener(e -> { setCode(COURSE_EXAMPLE, "course-example.txt"); });
            clear.addActionListener(e -> { setCode("", "untitled.txt"); editor.requestFocusInWindow(); });

            Ui.Card editorCard = new Ui.Card(null, null);
            JPanel bar = Ui.transparent(new BorderLayout());
            fileName.setIcon(Ui.icon(Ui.Glyph.FILE, 13, Theme.MUTED));
            fileName.setIconTextGap(7);
            bar.add(fileName, BorderLayout.WEST);
            bar.add(Ui.row(6, open, example, clear), BorderLayout.EAST);
            bar.setBorder(new EmptyBorder(0, 0, 10, 0));
            JScrollPane sp = Ui.scroll(editor);
            sp.setRowHeaderView(new LineNumbers(editor));
            sp.getViewport().setOpaque(true);
            sp.getViewport().setBackground(Theme.INPUT);
            sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
            JPanel ed = Ui.transparent(new BorderLayout());
            ed.add(bar, BorderLayout.NORTH);
            ed.add(sp, BorderLayout.CENTER);
            editorCard.content(ed);

            Ui.Card resultCard = new Ui.Card("Check result", null);
            resultCard.content(result);
            Ui.Card help = new Ui.Card("Supported instructions", null);
            JEditorPane h = Ui.text("<table cellpadding=2>"
                    + row("FP", "ADD.D  SUB.D  MUL.D  DIV.D")
                    + row("Integer", "ADDI  SUBI  DADD  DSUB  …")
                    + row("Loads", "LW  LD  L.S  L.D")
                    + row("Stores", "SW  SD  S.S  S.D")
                    + row("Branches", "BEQ  BNE  BEQZ  BNEZ")
                    + "</table><span style='color:#93A0B8'>Labels end with a colon (<b>LOOP:</b>). "
                    + "Immediates use <b>#</b>, e.g. <b>ADDI R1, R1, #8</b>. Comments start with <b>;</b>.</span>",
                    Theme.SMALL, Theme.TEXT);
            help.content(h);
            JPanel right = Ui.transparent(new BorderLayout());
            right.setPreferredSize(new Dimension(350, 10));
            right.add(Ui.vbox(14, resultCard, help), BorderLayout.NORTH);

            JPanel body = Ui.transparent(new BorderLayout(18, 0));
            body.add(editorCard, BorderLayout.CENTER);
            body.add(right, BorderLayout.EAST);
            view.add(body);

            Path def = Path.of("instructions.txt");
            if (Files.exists(def)) {
                try { setCode(Files.readString(def, StandardCharsets.UTF_8), "instructions.txt"); }
                catch (Exception ignored) { setCode("", "untitled.txt"); }
            } else {
                reparse();
            }
        }

        private String row(String k, String v) {
            return "<tr><td style='color:#93A0B8'>" + k + "</td><td style='font-family:monospace'>" + v + "</td></tr>";
        }

        private void setCode(String code, String name) {
            editor.setText(code.replace("\r\n", "\n"));
            editor.setCaretPosition(0);
            fileName.setText(name);
            setup.sourceName = name;
            reparse();
        }

        private void openFile() {
            JFileChooser chooser = new JFileChooser(new File("."));
            chooser.setDialogTitle("Open MIPS program");
            if (chooser.showOpenDialog(SetupWizard.this) == JFileChooser.APPROVE_OPTION) {
                try {
                    File f = chooser.getSelectedFile();
                    setCode(Files.readString(f.toPath(), StandardCharsets.UTF_8), f.getName());
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(SetupWizard.this, "Could not read the file: " + ex.getMessage(),
                            "Open file", JOptionPane.ERROR_MESSAGE);
                }
            }
        }

        private void reparse() {
            InstructionParser parser = new InstructionParser();
            String code = editor.getText();
            try {
                parsed = code.isBlank() ? null : parser.parse(code, fileName.getText());
                errors = List.of();
            } catch (IllegalArgumentException ex) {
                parsed = null;
                errors = parser.getErrors().isEmpty() ? List.of(ex.getMessage()) : parser.getErrors();
            }
            showResult();
            SwingUtilities.invokeLater(this::highlight);
            refreshStatus();
        }

        private void showResult() {
            result.removeAll();
            List<Component> parts = new ArrayList<>();
            if (editor.getText().isBlank()) {
                parts.add(Ui.text("No code yet. Open a file, load the course example, or start typing.", Theme.SMALL, Theme.MUTED));
            } else if (parsed == null) {
                JLabel t = Ui.label(errors.size() == 1 ? "1 problem found" : errors.size() + " problems found", Theme.BODY_B, Theme.DANGER);
                t.setIcon(Ui.icon(Ui.Glyph.X, 14, Theme.DANGER));
                t.setIconTextGap(8);
                parts.add(t);
                for (String err : errors.subList(0, Math.min(errors.size(), 8))) {
                    parts.add(Ui.text(esc(err), Theme.CODE_S, new Color(0xFECACA)));
                }
            } else {
                JLabel t = Ui.label("Program is valid", Theme.BODY_B, Theme.SUCCESS);
                t.setIcon(Ui.icon(Ui.Glyph.CHECK, 14, Theme.SUCCESS));
                t.setIconTextGap(8);
                parts.add(t);
                long mem = parsed.getInstructions().stream().filter(i -> i.isMemory()).count();
                long br = parsed.getInstructions().stream().filter(i -> i.isBranch()).count();
                JPanel stats = grid(3, 10, 0);
                stats.add(Ui.stat("instructions", Integer.toString(parsed.size()), Theme.TEXT));
                stats.add(Ui.stat("loads/stores", Long.toString(mem), Theme.C_MEM));
                stats.add(Ui.stat("branches", Long.toString(br), Theme.C_BRANCH));
                parts.add(stats);
                if (!parsed.getLabels().isEmpty()) {
                    parts.add(Ui.label("Labels: " + String.join(", ", parsed.getLabels().keySet()), Theme.SMALL, Theme.MUTED));
                }
                for (String w : parsed.getWarnings()) parts.add(Ui.text("<b>Warning:</b> " + esc(w), Theme.SMALL, Theme.WARN));
            }
            result.add(Ui.vbox(10, parts.toArray(new Component[0])), BorderLayout.NORTH);
            result.revalidate();
            result.repaint();
        }

        /** Simple syntax coloring: mnemonics, registers, immediates, labels and comments. */
        private void highlight() {
            StyledDocument doc = editor.getStyledDocument();
            String text;
            try { text = doc.getText(0, doc.getLength()); } catch (BadLocationException e) { return; }
            highlighting = true;
            try {
                doc.setCharacterAttributes(0, text.length(), style(Theme.TEXT, false), true);
                apply(doc, text, "(?m)^\\s*([A-Za-z_][\\w]*)\\s*:", 1, Theme.CYAN, true);
                apply(doc, text, "(?m)^(?:\\s*[A-Za-z_]\\w*\\s*:)?\\s*([A-Za-z][A-Za-z.]*)(?=\\s)", 1, Theme.ACCENT, true);
                apply(doc, text, "\\b([RrFf]\\d{1,2})\\b", 1, Theme.WARN, false);
                apply(doc, text, "(#-?\\d+)", 1, Theme.SUCCESS, false);
                apply(doc, text, "(?m)((?:;|//).*$)", 1, Theme.DIM, false);
                apply(doc, text, "(?m)^(\\s*#(?!-?\\d).*$)", 1, Theme.DIM, false);
            } finally {
                highlighting = false;
            }
        }

        private void apply(StyledDocument doc, String text, String regex, int group, Color c, boolean bold) {
            Matcher m = Pattern.compile(regex).matcher(text);
            while (m.find()) doc.setCharacterAttributes(m.start(group), m.end(group) - m.start(group), style(c, bold), false);
        }

        private AttributeSet style(Color c, boolean bold) {
            SimpleAttributeSet s = new SimpleAttributeSet();
            StyleConstants.setForeground(s, c);
            StyleConstants.setBold(s, bold);
            return s;
        }

        @Override List<String> problems() {
            if (editor.getText().isBlank()) return List.of("Enter or open a program");
            if (parsed == null) return List.of("Fix the problems in the program");
            return List.of();
        }

        @Override void reveal() { editor.requestFocusInWindow(); }

        @Override void save() {
            setup.program = parsed;
            setup.sourceCode = editor.getText();
            setup.sourceName = fileName.getText();
            setup.latencies.keySet().retainAll(setup.usedOpcodes().keySet());
        }
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Line numbers next to the code editor. */
    private static final class LineNumbers extends JComponent {
        private final JTextPane editor;
        LineNumbers(JTextPane editor) {
            this.editor = editor;
            editor.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { revalidate(); repaint(); }
                public void removeUpdate(DocumentEvent e) { revalidate(); repaint(); }
                public void changedUpdate(DocumentEvent e) { }
            });
            editor.addCaretListener(e -> repaint());
        }
        @Override public Dimension getPreferredSize() { return new Dimension(46, editor.getPreferredSize().height); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            g.setColor(Theme.mix(Theme.INPUT, Theme.BG, 0.5));
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setFont(Theme.CODE_S);
            FontMetrics fm = g.getFontMetrics();
            Element root = editor.getDocument().getDefaultRootElement();
            int caretLine = root.getElementIndex(editor.getCaretPosition());
            for (int i = 0; i < root.getElementCount(); i++) {
                try {
                    Rectangle2D r = editor.modelToView2D(root.getElement(i).getStartOffset());
                    if (r == null) continue;
                    String n = Integer.toString(i + 1);
                    g.setColor(i == caretLine ? Theme.TEXT : Theme.DIM);
                    g.drawString(n, getWidth() - fm.stringWidth(n) - 10, (int) (r.getY() + r.getHeight() - fm.getDescent() - 2));
                } catch (BadLocationException ignored) {
                    // line removed while painting
                }
            }
            g.dispose();
        }
    }

    // =====================================================================================
    //  Step 3: latencies
    // =====================================================================================

    private final class LatencyStep extends Step {
        private final Map<Opcode, Ui.Input> inputs = new LinkedHashMap<>();
        private final JPanel list = grid(2, 18, 6);

        LatencyStep() {
            super("Latencies", "How many execution cycles does each instruction type in your program need?");
            JPanel col = Ui.transparent(new BorderLayout(0, 16));
            col.add(Ui.banner("Only the instruction types that appear in your program are listed. "
                    + "Loads and stores are not listed: their time comes from the cache hit latency and miss penalty.",
                    Theme.ACCENT), BorderLayout.NORTH);
            col.add(list, BorderLayout.CENTER);
            view.add(page(col));
        }

        @Override void enter() {
            Map<Opcode, List<String>> used = setup.usedOpcodes();
            // Keep what was typed when coming back to the step.
            for (Map.Entry<Opcode, Ui.Input> e : inputs.entrySet()) {
                if (e.getValue().isValidValue()) setup.latencies.put(e.getKey(), parse(e.getValue()));
            }
            inputs.clear();
            list.removeAll();
            for (Map.Entry<Opcode, List<String>> e : used.entrySet()) {
                Opcode op = e.getKey();
                if (op.isLoad() || op.isStore()) continue; // timed by the cache hit latency and miss penalty
                String names = String.join(" / ", e.getValue());
                Ui.Input in = new Ui.Input(names, SimSetup.category(op) + " — " + countOf(op) + " in the program",
                        "e.g. " + example(op), "cycles", Ui.intRule(1, 100));
                in.setText(str(setup.latencies.get(op)));
                in.onChange(SetupWizard.this::refreshStatus);
                inputs.put(op, in);
                Ui.Card card = new Ui.Card(null, null);
                card.setAccent(SimulationRunner.execColor(op));
                card.content(in);
                list.add(card);
            }
            list.revalidate();
            list.repaint();
        }

        private long countOf(Opcode op) {
            return setup.program.getInstructions().stream().filter(i -> i.getOpcode() == op).count();
        }

        private int example(Opcode op) {
            return switch (SimSetup.category(op)) {
                case "FP add / sub" -> 2;
                case "FP multiply" -> 10;
                case "FP divide" -> 40;
                case "Load", "Store" -> 2;
                default -> 1;
            };
        }

        @Override List<String> problems() {
            List<String> p = new ArrayList<>();
            inputs.forEach((op, in) -> { if (!in.isValidValue()) p.add("Latency of " + op.mnemonic() + ": " + in.problem()); });
            return p;
        }

        @Override void reveal() { revealAll(new ArrayList<>(inputs.values())); }

        @Override void save() {
            setup.latencies.clear();
            inputs.forEach((op, in) -> setup.latencies.put(op, parse(in)));
        }
    }

    // =====================================================================================
    //  Step 4: stations and buffers (Tomasulo)
    // =====================================================================================

    private final class HardwareStep extends Step {
        private final Ui.Input add, mul, integer, load, store;
        private final List<Ui.Input> all;
        private final JComponent preview;

        HardwareStep() {
            super("Stations & buffers", "How many reservation stations and load/store buffers does the processor have?");
            add = new Ui.Input("FP add / sub stations", "Used by ADD.D and SUB.D", "e.g. 3", "stations", Ui.intRule(0, 12));
            mul = new Ui.Input("FP multiply / divide stations", "Used by MUL.D and DIV.D", "e.g. 2", "stations", Ui.intRule(0, 12));
            integer = new Ui.Input("Integer stations", "ADDI, SUBI, DADD… and all branches", "e.g. 2", "stations", Ui.intRule(0, 12));
            load = new Ui.Input("Load buffers", "LW, LD, L.S, L.D", "e.g. 3", "buffers", Ui.intRule(0, 12));
            store = new Ui.Input("Store buffers", "SW, SD, S.S, S.D", "e.g. 3", "buffers", Ui.intRule(0, 12));
            all = List.of(add, mul, integer, load, store);
            preview = new JComponent() {
                @Override public Dimension getPreferredSize() { return new Dimension(400, 210); }
                @Override protected void paintComponent(Graphics g0) { paintPreview((Graphics2D) g0.create(), getWidth()); }
            };
            for (Ui.Input in : all) in.onChange(() -> { preview.repaint(); refreshStatus(); });

            JPanel inputs = grid(2, 18, 10);
            for (Ui.Input in : all) { Ui.Card c = new Ui.Card(null, null); c.content(in); inputs.add(c); }
            Ui.Card prevCard = new Ui.Card("Live preview", "This is how the stations will appear in the simulator");
            prevCard.content(preview);
            JPanel col = Ui.transparent(new BorderLayout(0, 18));
            col.add(inputs, BorderLayout.NORTH);
            col.add(prevCard, BorderLayout.CENTER);
            view.add(page(col));
        }

        @Override boolean applies() { return selectedMode() == SimSetup.Mode.TOMASULO; }

        @Override void enter() {
            add.setText(str(setup.addStations));
            mul.setText(str(setup.mulStations));
            integer.setText(str(setup.intStations));
            load.setText(str(setup.loadBuffers));
            store.setText(str(setup.storeBuffers));
        }

        private void paintPreview(Graphics2D g, int width) {
            Theme.smooth(g);
            Object[][] groups = {{"FP ADD", "A", add, Theme.C_ADD}, {"FP MUL/DIV", "M", mul, Theme.C_MUL},
                    {"INTEGER", "I", integer, Theme.C_INT}, {"LOAD", "L", load, Theme.C_MEM}, {"STORE", "S", store, Theme.C_MEM}};
            int y = 4;
            for (Object[] gr : groups) {
                Ui.Input in = (Ui.Input) gr[2];
                Color c = (Color) gr[3];
                g.setFont(Theme.TINY_B);
                g.setColor(Theme.MUTED);
                g.drawString((String) gr[0], 0, y + 24);
                int n = in.isValidValue() ? parse(in) : 0;
                int x = 110;
                if (n == 0) {
                    g.setColor(Theme.DIM);
                    g.setFont(Theme.SMALL);
                    g.drawString(in.isValidValue() ? "none" : "enter a number", x, y + 24);
                }
                for (int i = 1; i <= n; i++) {
                    RoundRectangle2D r = new RoundRectangle2D.Double(x, y + 8, 54, 26, 8, 8);
                    g.setColor(Theme.alpha(c, 38));
                    g.fill(r);
                    g.setColor(Theme.alpha(c, 150));
                    g.draw(r);
                    g.setFont(Theme.SMALL_B);
                    String t = gr[1] + "" + i;
                    g.setColor(Theme.mix(c, Color.WHITE, 0.3));
                    g.drawString(t, x + (54 - g.getFontMetrics().stringWidth(t)) / 2, y + 26);
                    x += 62;
                    if (x > width - 60) break;
                }
                y += 40;
            }
            g.dispose();
        }

        @Override List<String> problems() {
            List<String> p = new ArrayList<>(problemsOf(all));
            // A unit with 0 entries is allowed, but the program can then never issue an instruction that needs it.
            Map<String, Ui.Input> units = new LinkedHashMap<>();
            units.put("FP add / sub", add); units.put("FP multiply", mul); units.put("FP divide", mul);
            units.put("Integer", integer); units.put("Branch", integer);
            units.put("Load", load); units.put("Store", store);
            java.util.Set<String> reported = new java.util.HashSet<>();
            for (Opcode op : setup.usedOpcodes().keySet()) {
                String cat = SimSetup.category(op);
                Ui.Input in = units.get(cat);
                if (in != null && in.isValidValue() && parse(in) == 0 && reported.add(cat))
                    p.add(cat + " instructions are in the program, so that unit needs at least 1 entry");
            }
            return p;
        }
        @Override void reveal() { revealAll(all); }
        @Override void save() {
            setup.addStations = parse(add);
            setup.mulStations = parse(mul);
            setup.intStations = parse(integer);
            setup.loadBuffers = parse(load);
            setup.storeBuffers = parse(store);
        }
    }

    /** Bytes as binary, one group of 8 bits per byte, e.g. "01000000 00010000". */
    static String binary(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            if (sb.length() > 0) sb.append(' ');
            String bits = Integer.toBinaryString(b & 0xFF);
            sb.append("0".repeat(8 - bits.length())).append(bits);
        }
        return sb.toString();
    }

    private SimSetup.Mode selectedMode() {
        Step first = steps.get(0);
        if (first instanceof ArchitectureStep a && a.combo.getSelectedItem() instanceof SimSetup.Mode m) return m;
        return setup.mode;
    }

    // =====================================================================================
    //  Step 5: cache
    // =====================================================================================

    private final class CacheStep extends Step {
        private final Ui.Input size, block, hit, miss;
        private final List<Ui.Input> all;
        private final JPanel derived = Ui.transparent(new BorderLayout());
        private final JPanel noMemory = Ui.transparent(new BorderLayout());

        CacheStep() {
            super("Data cache", "Size the fully associative data cache and set its timing. The cache starts empty.");
            size = new Ui.Input("Total cache size", "Bytes, at most the memory size (" + SimSetup.MEMORY_SIZE + ")", "e.g. 64", "bytes",
                    t -> { String p = Ui.intRule(1, SimSetup.MEMORY_SIZE).apply(t); return p; });
            block = new Ui.Input("Block size", "Bytes per cache line; must divide the cache size", "e.g. 16", "bytes", t -> {
                String p = Ui.intRule(1, SimSetup.MEMORY_SIZE).apply(t);
                if (p != null) return p;
                if (sizeValue() != null && sizeValue() % Integer.parseInt(t) != 0) return "The cache size (" + sizeValue() + ") must be a multiple of the block size";
                return null;
            });
            hit = new Ui.Input("Cache hit latency", "Cycles for an access that hits", "e.g. 1", "cycles", Ui.intRule(1, 100));
            miss = new Ui.Input("Cache miss penalty", "Extra cycles added on a miss (0 allowed)", "e.g. 10", "cycles", Ui.intRule(0, 1000));
            all = List.of(size, block, hit, miss);
            size.onChange(() -> block.refresh());
            for (Ui.Input in : all) in.onChange(() -> { updateDerived(); refreshStatus(); });

            JPanel inputs = grid(2, 18, 10);
            for (Ui.Input in : all) { Ui.Card c = new Ui.Card(null, null); c.content(in); inputs.add(c); }
            Ui.Card info = new Ui.Card("How addresses map to the cache", null);
            info.content(derived);
            JPanel col = Ui.transparent(null);
            col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
            for (JComponent c : new JComponent[]{noMemory, inputs, info}) {
                c.setAlignmentX(LEFT_ALIGNMENT);
                col.add(c);
                col.add(Ui.vgap(16));
            }
            view.add(page(col));
        }

        private Integer sizeValue() { return Ui.intRule(1, SimSetup.MEMORY_SIZE).apply(size.text()) == null ? Integer.parseInt(size.text()) : null; }

        @Override void enter() {
            size.setText(str(setup.cacheSize));
            block.setText(str(setup.blockSize));
            hit.setText(str(setup.hitLatency));
            miss.setText(str(setup.missPenalty));
            noMemory.removeAll();
            if (setup.program != null && !setup.usesMemory()) {
                noMemory.add(Ui.banner("Your program has no loads or stores, so the cache will never be accessed. "
                        + "The values are still required so the memory system can be built.", Theme.WARN));
            }
            updateDerived();
        }

        private void updateDerived() {
            derived.removeAll();
            JPanel col = Ui.transparent(null);
            col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
            boolean ok = size.isValidValue() && block.isValidValue();
            if (!ok) {
                col.add(Ui.label("Enter the cache size and block size to see the cache layout.", Theme.SMALL, Theme.MUTED));
            } else {
                int s = parse(size), b = parse(block), lines = s / b;
                col.add(Ui.label("<html><b>" + lines + "</b> line" + (lines == 1 ? "" : "s") + " of <b>" + b + "</b> bytes · fully associative · LRU replacement · write-through + write-allocate</html>",
                        Theme.BODY, Theme.TEXT));
                col.add(Ui.vgap(12));
                final int fb = b, fl = lines;
                JComponent strip = new JComponent() {
                    @Override public Dimension getPreferredSize() { return new Dimension(600, 44); }
                    @Override protected void paintComponent(Graphics g0) {
                        Graphics2D g = (Graphics2D) g0.create();
                        Theme.smooth(g);
                        int n = Math.min(fl, 16), w = Math.min(80, (getWidth() - 10) / Math.max(n, 1) - 6);
                        for (int i = 0; i < n; i++) {
                            int x = i * (w + 6);
                            g.setColor(Theme.alpha(Theme.C_MEM, 30));
                            g.fill(new RoundRectangle2D.Double(x, 4, w, 34, 8, 8));
                            g.setColor(Theme.alpha(Theme.C_MEM, 120));
                            g.draw(new RoundRectangle2D.Double(x, 4, w, 34, 8, 8));
                            g.setFont(Theme.TINY_B);
                            g.setColor(Theme.MUTED);
                            String t = "L" + i;
                            g.drawString(t, x + (w - g.getFontMetrics().stringWidth(t)) / 2, 25);
                        }
                        if (fl > 16) { g.setColor(Theme.MUTED); g.drawString("+" + (fl - 16) + " more", n * (w + 6), 25); }
                        g.dispose();
                    }
                };
                strip.setAlignmentX(LEFT_ALIGNMENT);
                col.add(strip);
                col.add(Ui.vgap(10));
                int addr = 24;
                col.add(Ui.label("<html>Block number = address ÷ " + fb + ", offset = address mod " + fb
                        + ".&nbsp; Example: address " + addr + " → block " + (addr / fb) + ", offset " + (addr % fb)
                        + ".<br>Main memory: " + SimSetup.MEMORY_SIZE + " bytes, byte-addressable (fixed).</html>", Theme.SMALL, Theme.MUTED));
                if (hit.isValidValue() && miss.isValidValue()) {
                    col.add(Ui.vgap(8));
                    col.add(Ui.label("<html>A load/store that <span style='color:#34D399'>hits</span> spends " + parse(hit)
                            + " cycle(s) in the cache; a <span style='color:#F87171'>miss</span> spends " + (parse(hit) + parse(miss))
                            + " (hit latency + miss penalty).</html>", Theme.SMALL, Theme.TEXT));
                }
            }
            for (Component c : col.getComponents()) ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
            derived.add(col, BorderLayout.NORTH);
            derived.revalidate();
            derived.repaint();
        }

        @Override List<String> problems() { return problemsOf(all); }
        @Override void reveal() { revealAll(all); }
        @Override void save() {
            setup.cacheSize = parse(size);
            setup.blockSize = parse(block);
            setup.hitLatency = parse(hit);
            setup.missPenalty = parse(miss);
        }
    }

    // =====================================================================================
    //  Step 6: registers
    // =====================================================================================

    private final class RegistersStep extends Step {
        private final Ui.Field[] ints = new Ui.Field[32];
        private final Ui.Field[] fps = new Ui.Field[32];
        private final JLabel summary = Ui.label(" ", Theme.SMALL, Theme.MUTED);

        RegistersStep() {
            super("Registers", "Preload the integer and floating-point register files. Empty means 0.");
            JPanel col = Ui.transparent(new BorderLayout(0, 16));
            JPanel top = Ui.transparent(new BorderLayout());
            Ui.Btn load = new Ui.Btn("Load registers file…", Ui.Glyph.FILE, Ui.Kind.SECONDARY);
            Ui.Btn clear = new Ui.Btn("Clear all", Ui.Glyph.TRASH, Ui.Kind.GHOST);
            load.addActionListener(e -> loadFile());
            clear.addActionListener(e -> { for (int i = 1; i < 32; i++) ints[i].setText(""); for (Ui.Field f : fps) f.setText(""); });
            top.add(summary, BorderLayout.WEST);
            top.add(Ui.row(6, load, clear), BorderLayout.EAST);
            col.add(top, BorderLayout.NORTH);
            JPanel cards = grid(2, 18, 0);
            cards.add(regCard("Integer registers", "R0 is always 0", ints, true));
            cards.add(regCard("Floating-point registers", "Shown as decimal values (double precision)", fps, false));
            col.add(cards, BorderLayout.CENTER);
            view.add(page(col));
        }

        private Ui.Card regCard(String title, String sub, Ui.Field[] fields, boolean integer) {
            Ui.Card card = new Ui.Card(title, sub);
            card.setAccent(integer ? Theme.C_INT : Theme.ACCENT);
            JPanel g = grid(4, 10, 8);
            for (int i = 0; i < 32; i++) {
                JPanel cell = Ui.transparent(new BorderLayout(6, 0));
                JLabel name = Ui.label((integer ? "R" : "F") + i, Theme.CODE_B, Theme.MUTED);
                name.setPreferredSize(new Dimension(32, 10));
                cell.add(name, BorderLayout.WEST);
                Ui.Field f = new Ui.Field(5).placeholder("0");
                f.setFont(Theme.CODE_S);
                f.setBorder(new EmptyBorder(6, 8, 6, 8));
                if (integer && i == 0) { f.setEnabled(false); f.setToolTipText("R0 is hard-wired to 0"); }
                f.getDocument().addDocumentListener(new DocumentListener() {
                    public void insertUpdate(DocumentEvent e) { changed(f, integer); }
                    public void removeUpdate(DocumentEvent e) { changed(f, integer); }
                    public void changedUpdate(DocumentEvent e) { }
                });
                fields[i] = f;
                cell.add(f, BorderLayout.CENTER);
                g.add(cell);
            }
            card.content(g);
            return card;
        }

        private void changed(Ui.Field f, boolean integer) {
            f.setInvalid(bad(f.getText().trim(), integer));
            f.setToolTipText(bad(f.getText().trim(), integer) ? (integer ? "Enter a whole number" : "Enter a number, e.g. 2.5") : null);
            updateSummary();
            refreshStatus();
        }

        private boolean bad(String t, boolean integer) {
            if (t.isEmpty()) return false;
            try { if (integer) Long.parseLong(t); else Double.parseDouble(t); return false; }
            catch (NumberFormatException e) { return true; }
        }

        private void updateSummary() {
            int n = 0;
            for (int i = 1; i < 32; i++) if (!ints[i].getText().isBlank()) n++;
            for (Ui.Field f : fps) if (!f.getText().isBlank()) n++;
            summary.setText(n == 0 ? "All registers start at 0." : n + " register" + (n == 1 ? "" : "s") + " preloaded; the rest start at 0.");
        }

        private void loadFile() {
            JFileChooser chooser = new JFileChooser(new File("."));
            chooser.setDialogTitle("Load registers (lines like R3 = 396 or F4 = 2.5)");
            if (chooser.showOpenDialog(SetupWizard.this) != JFileChooser.APPROVE_OPTION) return;
            try {
                int line = 0;
                for (String raw : Files.readAllLines(chooser.getSelectedFile().toPath())) {
                    line++;
                    String s = raw.contains("#") ? raw.substring(0, raw.indexOf('#')) : raw;
                    s = s.trim();
                    if (s.isEmpty()) continue;
                    String[] parts = s.split("=");
                    if (parts.length != 2) throw new IllegalArgumentException("line " + line + ": expected something like R3 = 396");
                    Register r = Register.parse(parts[0].trim());
                    if (r.isZeroRegister()) continue;
                    (r.isInteger() ? ints : fps)[r.number()].setText(parts[1].trim());
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(SetupWizard.this, "Could not load the registers: " + ex.getMessage(),
                        "Load registers", JOptionPane.ERROR_MESSAGE);
            }
        }

        @Override void enter() {
            for (int i = 0; i < 32; i++) {
                MemoryValue iv = setup.registers.get(Register.integer(i));
                MemoryValue fv = setup.registers.get(Register.floating(i));
                if (i > 0) ints[i].setText(iv == null ? "" : Long.toString(iv.asLong()));
                fps[i].setText(fv == null ? "" : Ui.num(fv.asDouble()).replaceAll("\\.00$", ".0"));
            }
            updateSummary();
        }

        @Override List<String> problems() {
            List<String> p = new ArrayList<>();
            for (int i = 1; i < 32; i++) if (bad(ints[i].getText().trim(), true)) p.add("R" + i + " is not a whole number");
            for (int i = 0; i < 32; i++) if (bad(fps[i].getText().trim(), false)) p.add("F" + i + " is not a number");
            return p;
        }

        @Override void reveal() {
            for (int i = 1; i < 32; i++) if (bad(ints[i].getText().trim(), true)) { ints[i].requestFocusInWindow(); return; }
            for (int i = 0; i < 32; i++) if (bad(fps[i].getText().trim(), false)) { fps[i].requestFocusInWindow(); return; }
        }

        @Override void save() {
            setup.registers.clear();
            for (int i = 1; i < 32; i++) {
                String t = ints[i].getText().trim();
                if (!t.isEmpty() && Long.parseLong(t) != 0) setup.registers.put(Register.integer(i), MemoryValue.ofLong(Long.parseLong(t)));
            }
            for (int i = 0; i < 32; i++) {
                String t = fps[i].getText().trim();
                if (!t.isEmpty() && Double.parseDouble(t) != 0) setup.registers.put(Register.floating(i), MemoryValue.ofDouble(Double.parseDouble(t)));
            }
        }
    }

    // =====================================================================================
    //  Step 7: memory
    // =====================================================================================

    private final class MemoryStep extends Step {
        private final List<MemRow> rows = new ArrayList<>();
        private final JPanel list = Ui.transparent(null);
        private final JLabel summary = Ui.label(" ", Theme.SMALL, Theme.MUTED);

        MemoryStep() {
            super("Memory", "Initial contents of data memory. Values are stored as their binary bytes (8 bytes per double).");
            list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
            JPanel col = Ui.transparent(new BorderLayout(0, 14));
            JPanel top = Ui.transparent(new BorderLayout(0, 12));
            top.add(Ui.banner("The project requires memory locations 0–79 to hold the doubles "
                    + "4, 2, 3, 6, 5, 10, 7, 8, 9, 9 (8 bytes each). They are preloaded below; you can edit, add or remove values.",
                    Theme.ACCENT), BorderLayout.NORTH);
            Ui.Btn addBtn = new Ui.Btn("Add value", Ui.Glyph.PLUS, Ui.Kind.SECONDARY);
            Ui.Btn course = new Ui.Btn("Restore course values", Ui.Glyph.RESET, Ui.Kind.SECONDARY);
            Ui.Btn clear = new Ui.Btn("Clear all", Ui.Glyph.TRASH, Ui.Kind.GHOST);
            addBtn.addActionListener(e -> { addRow(nextFreeAddress(), SimSetup.MemType.DOUBLE, ""); rows.get(rows.size() - 1).address.requestFocusInWindow(); });
            course.addActionListener(e -> fill(SimSetup.courseMemory()));
            clear.addActionListener(e -> fill(List.of()));
            JPanel bar = Ui.transparent(new BorderLayout());
            bar.add(summary, BorderLayout.WEST);
            bar.add(Ui.row(6, addBtn, course, clear), BorderLayout.EAST);
            top.add(bar, BorderLayout.SOUTH);
            col.add(top, BorderLayout.NORTH);
            Ui.Card card = new Ui.Card(null, null);
            JPanel inner = Ui.transparent(new BorderLayout(0, 6));
            JPanel head = Ui.transparent(new GridBagLayout());
            addRowCells(head, Ui.label("ADDRESS", Theme.TINY_B, Theme.MUTED), Ui.label("TYPE", Theme.TINY_B, Theme.MUTED),
                    Ui.label("VALUE", Theme.TINY_B, Theme.MUTED), Ui.label("BYTES IN MEMORY (BINARY, BIG-ENDIAN)", Theme.TINY_B, Theme.MUTED),
                    Box.createHorizontalStrut(40));
            inner.add(head, BorderLayout.NORTH);
            inner.add(list, BorderLayout.CENTER);
            card.content(inner);
            col.add(card, BorderLayout.CENTER);
            view.add(page(col));
            fill(setup.memory);
        }

        private void addRowCells(JPanel p, Component a, Component t, Component v, Component bytes, Component del) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridy = 0;
            c.insets = new Insets(0, 0, 0, 12);
            c.fill = GridBagConstraints.HORIZONTAL;
            c.anchor = GridBagConstraints.WEST; // centre every cell vertically so the bytes line up with the inputs
            c.gridx = 0; c.weightx = 0; setW(a, 120); p.add(a, c);
            c.gridx = 1; setW(t, 210); p.add(t, c);
            c.gridx = 2; setW(v, 170); p.add(v, c);
            c.gridx = 3; c.weightx = 1; p.add(bytes, c);
            c.gridx = 4; c.weightx = 0; c.insets = new Insets(0, 0, 0, 0); p.add(del, c);
        }

        private void setW(Component c, int w) {
            if (c instanceof JComponent j) j.setPreferredSize(new Dimension(w, j.getPreferredSize().height));
        }

        private void fill(List<SimSetup.MemInit> values) {
            rows.clear();
            list.removeAll();
            for (SimSetup.MemInit m : values) addRow(m.address(), m.type(), m.value());
            changed();
        }

        private int nextFreeAddress() {
            int end = 0;
            for (MemRow r : rows) {
                try { end = Math.max(end, Integer.parseInt(r.address.getText().trim()) + ((SimSetup.MemType) r.type.getSelectedItem()).bytes); }
                catch (NumberFormatException ignored) { }
            }
            return (end + 7) / 8 * 8;
        }

        private void addRow(int address, SimSetup.MemType type, String value) {
            MemRow r = new MemRow(address, type, value);
            rows.add(r);
            list.add(r);
            list.add(Ui.vgap(6));
            changed();
        }

        private void removeRow(MemRow r) {
            int i = list.getComponentZOrder(r);
            list.remove(r);
            if (i < list.getComponentCount()) list.remove(i);
            rows.remove(r);
            changed();
        }

        private void changed() {
            for (MemRow r : rows) r.refresh();
            summary.setText(rows.isEmpty() ? "Memory starts all zero." : rows.size() + " value" + (rows.size() == 1 ? "" : "s") + " preloaded; every other byte is 0.");
            list.revalidate();
            list.repaint();
            refreshStatus();
        }

        /** Problem of one row, or null. Checks the address range and overlaps with earlier rows. */
        private String problemOf(MemRow r) {
            int addr;
            try { addr = Integer.parseInt(r.address.getText().trim()); }
            catch (NumberFormatException e) { return "Address must be a whole number"; }
            SimSetup.MemType type = (SimSetup.MemType) r.type.getSelectedItem();
            if (addr < 0 || addr + type.bytes > SimSetup.MEMORY_SIZE) return "Address must be between 0 and " + (SimSetup.MEMORY_SIZE - type.bytes);
            String v = r.value.getText().trim();
            if (v.isEmpty()) return "A value is required";
            try { new SimSetup.MemInit(addr, type, v).toValue(); }
            catch (NumberFormatException e) { return type == SimSetup.MemType.DOUBLE ? "Enter a number, e.g. 2.5" : "Enter a whole number in range"; }
            for (MemRow o : rows) {
                if (o == r) break;
                try {
                    int oa = Integer.parseInt(o.address.getText().trim());
                    int ob = ((SimSetup.MemType) o.type.getSelectedItem()).bytes;
                    if (addr < oa + ob && oa < addr + type.bytes) return "Overlaps the value at address " + oa;
                } catch (NumberFormatException ignored) { }
            }
            return null;
        }

        private final class MemRow extends JPanel {
            final Ui.Field address = new Ui.Field(5), value = new Ui.Field(8);
            final JComboBox<SimSetup.MemType> type = Ui.combo(SimSetup.MemType.values());
            final JLabel bytes = Ui.label("", Theme.CODE_S, Theme.MUTED);
            final JLabel error = Ui.label("", Theme.SMALL, Theme.DANGER);

            MemRow(int addr, SimSetup.MemType t, String v) {
                super(new BorderLayout(0, 2));
                setOpaque(false);
                setAlignmentX(LEFT_ALIGNMENT);
                setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
                address.setText(Integer.toString(addr));
                address.setFont(Theme.CODE_S);
                value.setText(v);
                value.setFont(Theme.CODE_S);
                value.placeholder("value");
                type.setSelectedItem(t);
                type.setPreferredSize(new Dimension(210, 36));
                Ui.Btn del = new Ui.Btn("", Ui.Glyph.TRASH, Ui.Kind.GHOST);
                del.setToolTipText("Remove this value");
                del.addActionListener(e -> removeRow(this));
                JPanel line = Ui.transparent(new GridBagLayout());
                addRowCells(line, address, type, value, bytes, del);
                add(line, BorderLayout.CENTER);
                add(error, BorderLayout.SOUTH);
                DocumentListener dl = new DocumentListener() {
                    public void insertUpdate(DocumentEvent e) { changed(); }
                    public void removeUpdate(DocumentEvent e) { changed(); }
                    public void changedUpdate(DocumentEvent e) { }
                };
                address.getDocument().addDocumentListener(dl);
                value.getDocument().addDocumentListener(dl);
                type.addActionListener(e -> changed());
            }

            void refresh() {
                String p = problemOf(this);
                boolean addrBad = p != null && (p.startsWith("Address") || p.startsWith("Overlaps"));
                address.setInvalid(addrBad);
                value.setInvalid(p != null && !addrBad);
                error.setText(p == null ? "" : p);
                if (p == null) {
                    var mv = new SimSetup.MemInit(Integer.parseInt(address.getText().trim()),
                            (SimSetup.MemType) type.getSelectedItem(), value.getText().trim()).toValue();
                    int a = Integer.parseInt(address.getText().trim());
                    bytes.setText(a + "–" + (a + mv.byteCount() - 1) + ":  " + binary(mv.toBytes()));
                    bytes.setToolTipText("Hex: " + HexFormat.ofDelimiter(" ").withUpperCase().formatHex(mv.toBytes()));
                    bytes.setForeground(Theme.MUTED);
                } else {
                    bytes.setText("—");
                }
            }
        }

        @Override List<String> problems() {
            List<String> p = new ArrayList<>();
            for (MemRow r : rows) { String s = problemOf(r); if (s != null) p.add("Memory: " + s); }
            return p;
        }

        @Override void reveal() {
            for (MemRow r : rows) {
                String p = problemOf(r);
                if (p == null) continue;
                boolean addressProblem = p.startsWith("Address") || p.startsWith("Overlaps");
                (addressProblem ? r.address : r.value).requestFocusInWindow();
                r.scrollRectToVisible(new Rectangle(0, 0, r.getWidth(), r.getHeight()));
                return;
            }
        }

        @Override void save() {
            setup.memory.clear();
            for (MemRow r : rows) {
                setup.memory.add(new SimSetup.MemInit(Integer.parseInt(r.address.getText().trim()),
                        (SimSetup.MemType) r.type.getSelectedItem(), r.value.getText().trim()));
            }
            setup.memory.sort((a, b) -> Integer.compare(a.address(), b.address()));
        }
    }

    // =====================================================================================
    //  Step 8: review
    // =====================================================================================

    private final class ReviewStep extends Step {
        private final JPanel body = Ui.transparent(null);

        ReviewStep() {
            super("Review", "Check every value before the simulation starts. Use Edit to change anything.");
            body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
            view.add(page(body));
        }

        @Override void enter() {
            body.removeAll();
            body.add(full(Ui.banner("<b>Ready.</b> Press <b>Start simulation</b> to run the program. You can then step through it "
                    + "cycle by cycle, go back, or jump straight to the final cycle.", Theme.SUCCESS)));
            body.add(Ui.vgap(16));

            JPanel top = grid(2, 16, 16);
            top.add(card("Architecture & program", 1, kv(
                    "Architecture", setup.mode.title,
                    "Program", setup.sourceName,
                    "Instructions", setup.program.size() + " (" + setup.usedOpcodes().size() + " instruction types)",
                    "Branches", Long.toString(setup.branchCount()),
                    "Branch predictor", "2-bit counter, starts at 11"), code()));
            Map<Opcode, List<String>> used = setup.usedOpcodes();
            List<String> lat = new ArrayList<>();
            for (Map.Entry<Opcode, List<String>> e : used.entrySet()) {
                if (e.getKey().isLoad() || e.getKey().isStore()) continue; // timed by the cache, not entered
                lat.add(String.join(" / ", e.getValue()));
                lat.add(setup.latencies.get(e.getKey()) + " cycle" + (setup.latencies.get(e.getKey()) == 1 ? "" : "s"));
            }
            top.add(card("Execution latencies", 2, kv(lat.toArray(new String[0])), null));
            if (setup.mode == SimSetup.Mode.TOMASULO) {
                top.add(card("Stations & buffers", 3, kv(
                        "FP add / sub stations", str(setup.addStations),
                        "FP mul / div stations", str(setup.mulStations),
                        "Integer stations", str(setup.intStations),
                        "Load buffers", str(setup.loadBuffers),
                        "Store buffers", str(setup.storeBuffers)), null));
            }
            int lines = setup.cacheSize / setup.blockSize;
            top.add(card("Data cache", setup.mode == SimSetup.Mode.TOMASULO ? 4 : 3, kv(
                    "Total cache size", setup.cacheSize + " bytes",
                    "Block size", setup.blockSize + " bytes (" + lines + " line" + (lines == 1 ? "" : "s") + ")",
                    "Hit latency", setup.hitLatency + " cycle(s)",
                    "Miss penalty", setup.missPenalty + " cycle(s)",
                    "Organisation", "Fully associative, LRU, write-through"), null));
            List<String> regs = new ArrayList<>();
            setup.registers.forEach((r, v) -> { regs.add(r.toString()); regs.add(r.isInteger() ? Long.toString(v.asLong()) : Ui.num(v.asDouble())); });
            if (regs.isEmpty()) { regs.add("All registers"); regs.add("0"); }
            top.add(card("Registers", setup.mode == SimSetup.Mode.TOMASULO ? 5 : 4, kv(regs.toArray(new String[0])), null));
            List<String> mem = new ArrayList<>();
            for (SimSetup.MemInit m : setup.memory) {
                mem.add("Bytes " + m.address() + "–" + (m.address() + m.type().bytes - 1));
                mem.add(m.value() + "  (" + m.type().name().toLowerCase() + ")");
            }
            if (mem.isEmpty()) { mem.add("All bytes"); mem.add("0"); }
            top.add(card("Memory", setup.mode == SimSetup.Mode.TOMASULO ? 6 : 5, kv(mem.toArray(new String[0])), null));
            body.add(full(top));
            body.revalidate();
            body.repaint();
        }

        private JComponent full(JComponent c) { c.setAlignmentX(LEFT_ALIGNMENT); return c; }

        private JComponent code() {
            StringBuilder sb = new StringBuilder();
            for (var in : setup.program.getInstructions()) {
                for (String label : setup.program.getLabelsAt(in.getIndex())) sb.append(label).append(":\n");
                sb.append("    ").append(in).append('\n');
            }
            JTextArea area = new JTextArea(sb.toString().stripTrailing());
            area.setEditable(false);
            area.setFocusable(false);
            area.setOpaque(false);
            area.setFont(Theme.CODE_S);
            area.setForeground(Theme.MUTED);
            area.setBorder(new EmptyBorder(4, 0, 0, 0));
            return area;
        }

        private Ui.Card card(String title, int stepIndex, JComponent kv, JComponent extra) {
            Ui.Card c = new Ui.Card(title, null);
            Ui.Btn edit = new Ui.Btn("Edit", Ui.Glyph.EDIT, Ui.Kind.GHOST);
            edit.setBorder(new EmptyBorder(5, 10, 5, 10));
            edit.addActionListener(e -> jumpTo(active().get(stepIndex)));
            c.action(edit);
            JPanel col = Ui.transparent(new BorderLayout(0, 12));
            col.add(kv, BorderLayout.NORTH);
            if (extra != null) col.add(extra, BorderLayout.CENTER);
            c.content(col);
            return c;
        }

        private JComponent kv(String... pairs) {
            JPanel p = Ui.transparent(new GridBagLayout());
            GridBagConstraints c = new GridBagConstraints();
            c.anchor = GridBagConstraints.WEST;
            c.insets = new Insets(3, 0, 3, 18);
            int max = Math.min(pairs.length / 2, 12);
            for (int i = 0; i < max; i++) {
                c.gridy = i;
                c.gridx = 0; c.weightx = 0;
                p.add(Ui.label(pairs[2 * i], Theme.SMALL, Theme.MUTED), c);
                c.gridx = 1; c.weightx = 1;
                p.add(Ui.label(pairs[2 * i + 1], Theme.BODY_B, Theme.TEXT), c);
            }
            if (pairs.length / 2 > max) {
                c.gridy = max; c.gridx = 0;
                p.add(Ui.label("… and " + (pairs.length / 2 - max) + " more", Theme.SMALL, Theme.DIM), c);
            }
            return p;
        }

        @Override List<String> problems() { return List.of(); }
    }

    /** Lets the simulator screen return to the review step ("Edit configuration"). */
    public void showReview() {
        show(active().size() - 1);
    }
}
