package gui;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.List;
import java.util.function.IntConsumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * The timing diagram: one row per dynamic instruction, one column per clock cycle.
 *
 * Regular pipeline: IF / ID / EX (A1.., M1.., D1.. for the FP units) / MEM / WB and Stall cells,
 * like the timing sequence tables of Tutorial 2. Tomasulo: Issue, waiting for operands, the
 * execution cycles (colored by unit), waiting for the CDB and the write-result cycle.
 *
 * Only cycles up to the cycle being viewed are drawn, so stepping forward "grows" the diagram.
 * The left column (instructions) and the top row (cycle numbers) stay fixed while scrolling.
 * Hovering a cell explains it; clicking a cycle number jumps to that cycle.
 */
public final class TimingDiagram extends JPanel {
    private static final int ROW_H = 34;
    private static final int HEAD_H = 38;
    private static final int ROW_HEADER_W = 390;

    private List<Snapshot.Row> rows = List.of();
    private int totalCycles = 1;
    private int current;
    private boolean tomasulo;
    private int cellW = 48;
    private int hoverRow = -1, hoverCol = -1;
    private boolean follow = true;
    private IntConsumer onCycleClick = c -> {};

    private final Body body = new Body();
    private final ColumnHeader columnHeader = new ColumnHeader();
    private final RowHeader rowHeader = new RowHeader();
    private final JScrollPane scroll;
    private final JPanel legend = Ui.row(14);

    public TimingDiagram() {
        super(new BorderLayout(0, 12));
        setOpaque(false);

        JPanel top = Ui.transparent(new BorderLayout());
        top.add(legend, BorderLayout.CENTER);
        JPanel zoom = Ui.row(6);
        JCheckBox followBox = new JCheckBox("Follow current cycle", true);
        followBox.setOpaque(false);
        followBox.setForeground(Theme.MUTED);
        followBox.setFont(Theme.SMALL);
        followBox.setFocusPainted(false);
        followBox.addActionListener(e -> { follow = followBox.isSelected(); revealCurrent(); });
        zoom.add(followBox);
        zoom.add(Ui.hgap(8));
        zoom.add(Ui.label("Zoom", Theme.SMALL, Theme.MUTED));
        Ui.Btn minus = new Ui.Btn("−", Ui.Kind.SECONDARY);
        Ui.Btn plus = new Ui.Btn("+", Ui.Kind.SECONDARY);
        for (Ui.Btn b : new Ui.Btn[]{minus, plus}) { b.setBorder(new EmptyBorder(4, 11, 4, 11)); zoom.add(b); }
        minus.setToolTipText("Narrower cycles");
        plus.setToolTipText("Wider cycles");
        minus.addActionListener(e -> setCellWidth(cellW - 8));
        plus.addActionListener(e -> setCellWidth(cellW + 8));
        top.add(zoom, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        scroll = Ui.scroll(body);
        scroll.setColumnHeaderView(columnHeader);
        scroll.setRowHeaderView(rowHeader);
        scroll.setCorner(JScrollPane.UPPER_LEFT_CORNER, new Corner());
        scroll.getViewport().setBackground(Theme.CARD);
        scroll.getViewport().setOpaque(true);
        scroll.getColumnHeader().setOpaque(false);
        scroll.getRowHeader().setOpaque(false);
        JPanel frame = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                g.setColor(Theme.CARD);
                g.fill(new RoundRectangle2D.Double(0, 0, getWidth() - 1, getHeight() - 1, 14, 14));
                g.setColor(Theme.BORDER);
                g.draw(new RoundRectangle2D.Double(0, 0, getWidth() - 1, getHeight() - 1, 14, 14));
                g.dispose();
            }
        };
        frame.setOpaque(false);
        frame.setBorder(new EmptyBorder(6, 6, 6, 6));
        frame.add(scroll);
        add(frame, BorderLayout.CENTER);

        MouseAdapter wheelZoom = new MouseAdapter() {
            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                if (e.isControlDown()) setCellWidth(cellW - e.getWheelRotation() * 6);
                else scroll.dispatchEvent(SwingUtilities.convertMouseEvent(body, e, scroll));
            }
        };
        body.addMouseWheelListener(wheelZoom);
    }

    public void onCycleClick(IntConsumer c) { onCycleClick = c; }

    public void setLegend(boolean tomasuloMode) {
        legend.removeAll();
        if (tomasuloMode) {
            legend.add(Ui.legend("Issue", Theme.C_FETCH));
            legend.add(Ui.legend("Wait operands", Theme.DIM));
            legend.add(Ui.legend("Integer", Theme.C_INT));
            legend.add(Ui.legend("FP add/sub", Theme.C_ADD));
            legend.add(Ui.legend("FP mul", Theme.C_MUL));
            legend.add(Ui.legend("FP div", Theme.C_DIV));
            legend.add(Ui.legend("Load/store", Theme.C_MEM));
            legend.add(Ui.legend("Branch", Theme.C_BRANCH));
            legend.add(Ui.legend("Wait CDB", Theme.alpha(Theme.C_WB, 120)));
            legend.add(Ui.legend("Write result", Theme.C_WB));
        } else {
            legend.add(Ui.legend("IF", Theme.C_FETCH));
            legend.add(Ui.legend("ID", Theme.C_DECODE));
            legend.add(Ui.legend("EX integer", Theme.C_INT));
            legend.add(Ui.legend("A FP add", Theme.C_ADD));
            legend.add(Ui.legend("M FP mul", Theme.C_MUL));
            legend.add(Ui.legend("D FP div", Theme.C_DIV));
            legend.add(Ui.legend("MEM", Theme.C_MEM));
            legend.add(Ui.legend("WB", Theme.C_WB));
            legend.add(Ui.legend("Stall", Theme.C_STALL));
        }
        legend.add(Ui.legend("Flushed", Theme.C_FLUSH));
        legend.revalidate();
        legend.repaint();
    }

    /** Shows the rows of a snapshot. totalCycles = number of cycles of the whole run (fixed width). */
    public void setData(List<Snapshot.Row> rows, int totalCycles, int current, boolean tomasuloMode) {
        boolean sizeChanged = rows.size() != this.rows.size() || totalCycles != this.totalCycles;
        if (tomasuloMode != tomasulo || legend.getComponentCount() == 0) setLegend(tomasuloMode);
        this.rows = rows;
        this.totalCycles = Math.max(1, totalCycles);
        this.current = current;
        this.tomasulo = tomasuloMode;
        if (sizeChanged) revalidateAll();
        repaintAll();
        revealCurrent();
    }

    private void setCellWidth(int w) {
        cellW = Math.max(30, Math.min(96, w));
        revalidateAll();
        repaintAll();
        revealCurrent();
    }

    private void revalidateAll() {
        body.revalidate();
        columnHeader.revalidate();
        rowHeader.revalidate();
    }

    private void repaintAll() {
        body.repaint();
        columnHeader.repaint();
        rowHeader.repaint();
    }

    private void revealCurrent() {
        if (!follow || current < 1) return;
        SwingUtilities.invokeLater(() -> {
            Rectangle view = scroll.getViewport().getViewRect();
            int x = (current - 1) * cellW;
            int newX = view.x;
            if (x + cellW * 3 > view.x + view.width) newX = x + cellW * 3 - view.width;
            if (x - cellW < view.x) newX = Math.max(0, x - cellW * 2);
            int lastRow = -1;
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).cells().apply(current) != null) lastRow = i;
            int newY = view.y;
            if (lastRow >= 0) {
                int y = lastRow * ROW_H;
                if (y + ROW_H * 2 > view.y + view.height) newY = y + ROW_H * 2 - view.height;
            }
            if (newX != view.x || newY != view.y) {
                scroll.getViewport().setViewPosition(new Point(Math.max(0, newX), Math.max(0, newY)));
            }
        });
    }

    // =====================================================================================

    private static String describe(String label, boolean tomasulo) {
        if (label.startsWith("EX")) {
            String n = label.substring(2);
            return tomasulo ? "Executing (cycle " + n + " in the unit)" : (n.isEmpty() ? "Execute (integer unit)" : "Execute, cycle " + n);
        }
        if (label.matches("A\\d+")) return "FP adder, stage " + label.substring(1);
        if (label.matches("M\\d+")) return "FP multiplier, stage " + label.substring(1);
        if (label.matches("D\\d+")) return "FP divider, stage " + label.substring(1);
        return switch (label) {
            case "IS" -> "Issued to a reservation station / buffer";
            case "~op" -> "Waiting for operands (RAW hazard) or for its memory turn";
            case "~cdb" -> "Finished; waiting for the common data bus";
            case "BR" -> "Branch resolved";
            case "WB" -> tomasulo ? "Result broadcast on the CDB" : "Write back";
            case "IF" -> "Instruction fetch";
            case "ID" -> "Instruction decode / register read";
            case "MEM" -> "Data cache access";
            case "Stall" -> "Stalled (hazard)";
            default -> label;
        };
    }

    private Color colorOf(Snapshot.Row row, String label) {
        if (row.flushed()) return Theme.C_FLUSH;
        if (label.startsWith("EX") || label.equals("BR")) {
            return label.equals("BR") ? Theme.C_BRANCH : tomasulo ? row.execColor() : Theme.C_INT;
        }
        return Theme.forStage(label);
    }

    /** The scrolling area with the cells. */
    private final class Body extends JComponent implements Scrollable {
        Body() {
            setOpaque(true);
            setToolTipText("");
            MouseAdapter m = new MouseAdapter() {
                @Override public void mouseMoved(MouseEvent e) {
                    int r = e.getY() / ROW_H, c = e.getX() / cellW + 1;
                    if (r != hoverRow || c != hoverCol) { hoverRow = r; hoverCol = c; repaintAll(); }
                }
                @Override public void mouseExited(MouseEvent e) { hoverRow = hoverCol = -1; repaintAll(); }
                @Override public void mouseClicked(MouseEvent e) {
                    int c = e.getX() / cellW + 1;
                    if (c >= 1 && c <= totalCycles) onCycleClick.accept(c);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        @Override public Dimension getPreferredSize() {
            return new Dimension(totalCycles * cellW + 24, Math.max(rows.size(), 1) * ROW_H + 8);
        }

        @Override public String getToolTipText(MouseEvent e) {
            int r = e.getY() / ROW_H, c = e.getX() / cellW + 1;
            if (r < 0 || r >= rows.size() || c < 1) return null;
            Snapshot.Row row = rows.get(r);
            String label = c <= current ? row.cells().apply(c) : null;
            StringBuilder sb = new StringBuilder("<html><b>Cycle ").append(c).append("</b> &nbsp;·&nbsp; ")
                    .append(row.id()).append(" <span style='font-family:monospace'>").append(row.instruction()).append("</span><br>");
            if (c > current) sb.append("<i>Not simulated yet (you are viewing cycle ").append(current).append(")</i>");
            else if (label == null) sb.append("<span style='color:#93A0B8'>Not in the pipeline this cycle</span>");
            else sb.append(label.startsWith("~") ? "" : "<b>" + label + "</b> &mdash; ").append(describe(label, tomasulo));
            if (!row.note().isEmpty()) sb.append("<br><span style='color:#FBBF24'>").append(row.note()).append("</span>");
            if (row.flushed()) sb.append("<br><span style='color:#F87171'>Flushed: wrong-path instruction</span>");
            return sb.append("</html>").toString();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            Rectangle clip = g.getClipBounds();
            g.setColor(Theme.CARD);
            g.fill(clip);
            int w = getWidth();
            int firstRow = Math.max(0, clip.y / ROW_H), lastRow = Math.min(rows.size() - 1, (clip.y + clip.height) / ROW_H);
            int firstCol = Math.max(1, clip.x / cellW + 1), lastCol = Math.min(totalCycles, (clip.x + clip.width) / cellW + 1);

            // Row stripes and hover row
            for (int r = firstRow; r <= lastRow; r++) {
                if (r % 2 == 1) { g.setColor(Theme.ROW_ALT); g.fillRect(clip.x, r * ROW_H, clip.width, ROW_H); }
                if (r == hoverRow) { g.setColor(Theme.alpha(Theme.ACCENT, 22)); g.fillRect(clip.x, r * ROW_H, clip.width, ROW_H); }
            }
            // Not simulated yet: dim the columns after the current cycle
            int futureX = current * cellW;
            if (futureX < clip.x + clip.width) {
                g.setColor(Theme.alpha(Theme.BG, 110));
                g.fillRect(Math.max(futureX, clip.x), clip.y, clip.x + clip.width - Math.max(futureX, clip.x), clip.height);
            }
            // Grid
            for (int c = firstCol; c <= lastCol + 1; c++) {
                int x = (c - 1) * cellW;
                g.setColor(c % 5 == 1 ? Theme.alpha(Theme.BORDER_HI, 120) : Theme.alpha(Theme.BORDER, 90));
                g.fillRect(x, clip.y, 1, clip.height);
            }
            // Hover column and current cycle column
            if (hoverCol >= 1) { g.setColor(Theme.alpha(Theme.ACCENT, 18)); g.fillRect((hoverCol - 1) * cellW, clip.y, cellW, clip.height); }
            if (current >= 1) {
                int x = (current - 1) * cellW;
                g.setColor(Theme.alpha(Theme.ACCENT, 34));
                g.fillRect(x, clip.y, cellW, clip.height);
                g.setColor(Theme.alpha(Theme.ACCENT, 160));
                g.fillRect(x, clip.y, 1, clip.height);
                g.fillRect(x + cellW - 1, clip.y, 1, clip.height);
            }

            // Cells
            g.setFont(cellW < 40 ? Theme.sans(Font.BOLD, 9.5f) : Theme.TINY_B);
            FontMetrics fm = g.getFontMetrics();
            for (int r = firstRow; r <= lastRow; r++) {
                Snapshot.Row row = rows.get(r);
                int y = r * ROW_H;
                int lastDrawn = -1;
                for (int c = firstCol; c <= Math.min(lastCol, current); c++) {
                    String label = row.cells().apply(c);
                    if (label == null) continue;
                    lastDrawn = c;
                    int x = (c - 1) * cellW;
                    paintCell(g, fm, row, label, x, y, c == current);
                }
                if (row.flushed() && lastDrawn > 0) {
                    g.setColor(Theme.alpha(Theme.DANGER, 150));
                    g.setStroke(new BasicStroke(1.5f));
                    int x0 = (firstCol - 1) * cellW;
                    for (int c = firstCol; c <= lastDrawn; c++) if (row.cells().apply(c) != null) { x0 = (c - 1) * cellW; break; }
                    g.drawLine(x0 + 4, y + ROW_H / 2, lastDrawn * cellW - 4, y + ROW_H / 2);
                }
            }
            if (rows.isEmpty()) {
                g.setColor(Theme.MUTED);
                g.setFont(Theme.BODY);
                g.drawString("No instruction has been fetched yet. Step forward to see the diagram grow.", 16, 28);
            }
            g.dispose();
        }

        private void paintCell(Graphics2D g, FontMetrics fm, Snapshot.Row row, String label, int x, int y, boolean now) {
            int pad = 3;
            int cx = x + pad, cy = y + 6, cw = cellW - pad * 2, ch = ROW_H - 12;
            if (label.equals("~op") || label.equals("~cdb")) {
                Color col = label.equals("~op") ? Theme.DIM : Theme.alpha(Theme.C_WB, 150);
                if (row.flushed()) col = Theme.alpha(Theme.C_FLUSH, 120);
                g.setColor(col);
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{2f, 5f}, 0));
                g.drawLine(x + 6, y + ROW_H / 2, x + cellW - 6, y + ROW_H / 2);
                return;
            }
            RoundRectangle2D shape = new RoundRectangle2D.Double(cx, cy, cw, ch, 9, 9);
            Color col = colorOf(row, label);
            if (label.equals("Stall")) {
                g.setColor(Theme.alpha(Theme.C_STALL, 45));
                g.fill(shape);
                Shape old = g.getClip();
                g.clip(shape);
                g.setColor(Theme.alpha(Theme.C_STALL, 110));
                g.setStroke(new BasicStroke(1.4f));
                for (int k = -ch; k < cw; k += 6) g.drawLine(cx + k, cy + ch, cx + k + ch, cy);
                g.setClip(old);
                g.setColor(Theme.alpha(Theme.C_STALL, 200));
                g.draw(shape);
                String t = cellW >= 46 ? "Stall" : "S";
                g.setColor(new Color(0xFECACA));
                g.drawString(t, cx + (cw - fm.stringWidth(t)) / 2, cy + (ch + fm.getAscent()) / 2 - 2);
                return;
            }
            g.setPaint(new GradientPaint(0, cy, Theme.mix(col, Color.WHITE, row.flushed() ? 0 : 0.12), 0, cy + ch, col));
            g.fill(shape);
            if (now && !row.flushed()) {
                g.setColor(Theme.alpha(Color.WHITE, 200));
                g.setStroke(new BasicStroke(1.6f));
                g.draw(shape);
            }
            String t = label;
            if (fm.stringWidth(t) > cw - 4 && t.startsWith("EX")) t = "E" + t.substring(2);
            if (fm.stringWidth(t) > cw - 4) t = t.substring(0, 1);
            g.setColor(row.flushed() ? Theme.mix(Theme.TEXT, Theme.C_FLUSH, 0.4) : new Color(0x0B1120));
            g.drawString(t, cx + (cw - fm.stringWidth(t)) / 2, cy + (ch + fm.getAscent()) / 2 - 2);
        }

        public Dimension getPreferredScrollableViewportSize() { return new Dimension(800, 400); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return o == SwingConstants.VERTICAL ? ROW_H : cellW; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return o == SwingConstants.VERTICAL ? r.height : r.width; }
        public boolean getScrollableTracksViewportWidth() { return getParent() != null && getParent().getWidth() > getPreferredSize().width; }
        public boolean getScrollableTracksViewportHeight() { return getParent() != null && getParent().getHeight() > getPreferredSize().height; }
    }

    /** Cycle numbers along the top. */
    private final class ColumnHeader extends JComponent {
        ColumnHeader() {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Click a cycle number to jump to that cycle");
            MouseAdapter m = new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    int c = e.getX() / cellW + 1;
                    if (c >= 1 && c <= totalCycles) onCycleClick.accept(c);
                }
                @Override public void mouseMoved(MouseEvent e) {
                    int c = e.getX() / cellW + 1;
                    if (c != hoverCol) { hoverCol = c; hoverRow = -1; repaintAll(); }
                }
                @Override public void mouseExited(MouseEvent e) { hoverCol = -1; repaintAll(); }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        @Override public Dimension getPreferredSize() { return new Dimension(totalCycles * cellW + 24, HEAD_H); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            Rectangle clip = g.getClipBounds();
            g.setColor(Theme.CARD);
            g.fill(clip);
            g.setColor(Theme.BORDER);
            g.fillRect(clip.x, HEAD_H - 1, clip.width, 1);
            int firstCol = Math.max(1, clip.x / cellW + 1), lastCol = Math.min(totalCycles, (clip.x + clip.width) / cellW + 1);
            g.setFont(Theme.SMALL_B);
            FontMetrics fm = g.getFontMetrics();
            for (int c = firstCol; c <= lastCol; c++) {
                int x = (c - 1) * cellW;
                String t = Integer.toString(c);
                int tx = x + (cellW - fm.stringWidth(t)) / 2, ty = HEAD_H / 2 + fm.getAscent() / 2 - 2;
                if (c == current) {
                    g.setPaint(new GradientPaint(0, 6, Theme.ACCENT, 0, HEAD_H - 6, Theme.ACCENT_DARK));
                    g.fill(new RoundRectangle2D.Double(x + 4, 7, cellW - 8, HEAD_H - 14, 10, 10));
                    g.setColor(Color.WHITE);
                } else if (c == hoverCol) {
                    g.setColor(Theme.CARD_HI);
                    g.fill(new RoundRectangle2D.Double(x + 4, 7, cellW - 8, HEAD_H - 14, 10, 10));
                    g.setColor(Theme.TEXT);
                } else {
                    g.setColor(c > current ? Theme.DIM : Theme.MUTED);
                }
                g.drawString(t, tx, ty);
            }
            g.dispose();
        }
    }

    /** Fixed left column: id, instruction, unit / station and status. */
    private final class RowHeader extends JComponent {
        RowHeader() { setToolTipText(""); }

        @Override public Dimension getPreferredSize() { return new Dimension(ROW_HEADER_W, Math.max(rows.size(), 1) * ROW_H + 8); }

        @Override public String getToolTipText(MouseEvent e) {
            int r = e.getY() / ROW_H;
            if (r < 0 || r >= rows.size()) return null;
            Snapshot.Row row = rows.get(r);
            return "<html><b>" + row.id() + "</b> " + row.instruction() + "<br>Status: " + row.status()
                    + (row.note().isEmpty() ? "" : "<br>" + row.note()) + "</html>";
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            Rectangle clip = g.getClipBounds();
            g.setColor(Theme.CARD);
            g.fill(clip);
            int firstRow = Math.max(0, clip.y / ROW_H), lastRow = Math.min(rows.size() - 1, (clip.y + clip.height) / ROW_H);
            for (int r = firstRow; r <= lastRow; r++) {
                Snapshot.Row row = rows.get(r);
                int y = r * ROW_H, cy = y + ROW_H / 2;
                if (r % 2 == 1) { g.setColor(Theme.ROW_ALT); g.fillRect(0, y, getWidth(), ROW_H); }
                if (r == hoverRow) { g.setColor(Theme.alpha(Theme.ACCENT, 22)); g.fillRect(0, y, getWidth(), ROW_H); }
                boolean active = current >= 1 && row.cells().apply(current) != null;
                if (active) { g.setColor(Theme.ACCENT); g.fill(new RoundRectangle2D.Double(2, y + 7, 3, ROW_H - 14, 3, 3)); }
                g.setFont(Theme.CODE_S);
                FontMetrics fm = g.getFontMetrics();
                g.setColor(Theme.DIM);
                g.drawString(row.id(), 12, cy + fm.getAscent() / 2 - 1);
                g.setFont(Theme.CODE_B);
                fm = g.getFontMetrics();
                g.setColor(row.flushed() ? Theme.DIM : active ? Color.WHITE : Theme.TEXT);
                String text = row.instruction();
                while (fm.stringWidth(text) > 190 && text.length() > 4) text = text.substring(0, text.length() - 2);
                if (!text.equals(row.instruction())) text += "…";
                g.drawString(text, 56, cy + fm.getAscent() / 2 - 1);
                if (row.flushed()) {
                    g.setColor(Theme.alpha(Theme.DANGER, 170));
                    g.drawLine(54, cy, 56 + fm.stringWidth(text) + 2, cy);
                }
                g.setFont(Theme.TINY_B);
                fm = g.getFontMetrics();
                g.setColor(Theme.MUTED);
                g.drawString(row.unit(), 254, cy + fm.getAscent() / 2 - 1);
                String status = shortStatus(row.status());
                Ui.drawPill(g, status, 300, cy, Theme.forStatus(row.status()), false);
            }
            g.setColor(Theme.BORDER);
            g.fillRect(getWidth() - 1, clip.y, 1, clip.height);
            g.dispose();
        }
    }

    private static String shortStatus(String s) {
        return switch (s) {
            case "WAITING_CDB" -> "CDB";
            case "WAITING_WRITE" -> "WRITE";
            case "WAITING_DECISION" -> "DECIDE";
            case "WAITING_MEMORY", "EXECUTING_MEMORY" -> "MEMORY";
            case "EXECUTING" -> "EXEC";
            case "COMPLETED" -> "DONE";
            case "FLUSHED" -> "FLUSH";
            default -> s.length() > 7 ? s.substring(0, 7) : s;
        };
    }

    private final class Corner extends JComponent {
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            g.setColor(Theme.CARD);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(Theme.BORDER);
            g.fillRect(0, getHeight() - 1, getWidth(), 1);
            g.fillRect(getWidth() - 1, 0, 1, getHeight());
            g.setFont(Theme.TINY_B);
            g.setColor(Theme.MUTED);
            int y = getHeight() / 2 + 4;
            g.drawString("#", 12, y);
            g.drawString("INSTRUCTION", 56, y);
            g.drawString(tomasulo ? "RS" : "UNIT", 254, y);
            g.drawString("STATUS", 300, y);
            g.dispose();
        }
    }
}
