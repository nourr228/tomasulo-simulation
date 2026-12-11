package gui;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;

/**
 * The small widget kit the GUI is built from: painted buttons, cards, badges, validated number
 * fields, dark tables that highlight what changed since the previous cycle, scroll panes,
 * dropdowns, segmented tabs and vector icons. Everything is drawn with Java2D, so no external
 * library is needed (only the JDK).
 */
public final class Ui {
    private Ui() {}

    // =====================================================================================
    //  Text helpers
    // =====================================================================================

    public static JLabel label(String text, Font font, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(font);
        l.setForeground(color);
        return l;
    }

    /** A label that wraps its text to the given width. */
    public static JLabel wrap(String text, Font font, Color color, int width) {
        JLabel l = label("<html><div style='width:" + width + "px'>" + text + "</div></html>", font, color);
        return l;
    }

    /**
     * Read-only HTML text that wraps to whatever width its container gives it (unlike a JLabel,
     * its height follows the wrapped text). Used for banners and long explanations.
     */
    public static JEditorPane text(String html, Font font, Color color) {
        JEditorPane p = new JEditorPane("text/html", "<html><body>" + html + "</body></html>") {
            @Override public Dimension getMinimumSize() { return new Dimension(40, super.getMinimumSize().height); }
        };
        p.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        p.setFont(font);
        p.setForeground(color);
        p.setEditable(false);
        p.setFocusable(false);
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder());
        p.setHighlighter(null);
        return p;
    }

    /** A panel for scroll panes that always matches the viewport width (so content wraps instead of scrolling sideways). */
    public static class Page extends JPanel implements Scrollable {
        public Page(LayoutManager layout) { super(layout); setOpaque(false); }
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return getParent() != null && getParent().getHeight() > getPreferredSize().height; }
    }

    /** Scrollable page whose content sits at the top and follows the viewport width. */
    public static JScrollPane page(JComponent inner, Insets pad) {
        Page holder = new Page(new BorderLayout());
        holder.add(inner, BorderLayout.NORTH);
        holder.setBorder(new EmptyBorder(pad));
        return scroll(holder);
    }

    /** Vertical stack where every child takes the full width. */
    public static JPanel vbox(int gap, Component... parts) {
        JPanel p = transparent(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.NORTHWEST;
        for (int i = 0; i < parts.length; i++) {
            c.gridy = i;
            c.insets = new Insets(i == 0 ? 0 : gap, 0, 0, 0);
            p.add(parts[i], c);
        }
        return p;
    }

    public static JPanel row(int gap, Component... parts) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, gap, 0));
        p.setOpaque(false);
        for (Component c : parts) p.add(c);
        return p;
    }

    public static JPanel transparent(LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }

    public static Component vgap(int h) { return Box.createVerticalStrut(h); }
    public static Component hgap(int w) { return Box.createHorizontalStrut(w); }

    /** Formats a double for display: 4 -> "4.00", 2.5 -> "2.50", 0.333333 -> "0.333333". */
    public static String num(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) return Double.toString(d);
        if (Math.abs(d * 100 - Math.rint(d * 100)) < 1e-9 && Math.abs(d) < 1e13) return String.format("%.2f", d);
        String s = String.format("%.6f", d);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s + "0" : s;
    }

    // =====================================================================================
    //  Icons (vector, so they look sharp at any scale)
    // =====================================================================================

    public enum Glyph { PLAY, PAUSE, PREV, NEXT, FIRST, LAST, BACK, CHECK, FILE, PLUS, TRASH, EDIT, BOLT, RESET, CHIP, X }

    public static Icon icon(Glyph glyph, int size, Color color) {
        return new Icon() {
            public int getIconWidth() { return size; }
            public int getIconHeight() { return size; }
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                g.translate(x, y);
                g.scale(size / 16.0, size / 16.0);
                Color col = c != null && !c.isEnabled() ? Theme.DIM : color;
                g.setColor(col);
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                switch (glyph) {
                    case PLAY -> g.fill(tri(4, 2.5, 13.5, 8, 4, 13.5));
                    case PAUSE -> { g.fill(new RoundRectangle2D.Double(3.5, 2.5, 3.2, 11, 1.5, 1.5));
                        g.fill(new RoundRectangle2D.Double(9.3, 2.5, 3.2, 11, 1.5, 1.5)); }
                    case PREV -> g.fill(tri(12, 2.5, 3, 8, 12, 13.5));
                    case NEXT -> g.fill(tri(4, 2.5, 13, 8, 4, 13.5));
                    case FIRST -> { g.fill(tri(13, 2.5, 5, 8, 13, 13.5)); g.fill(new RoundRectangle2D.Double(2.5, 2.5, 2.4, 11, 1, 1)); }
                    case LAST -> { g.fill(tri(3, 2.5, 11, 8, 3, 13.5)); g.fill(new RoundRectangle2D.Double(11.1, 2.5, 2.4, 11, 1, 1)); }
                    case BACK -> { g.draw(new Line2D.Double(13, 8, 3.5, 8)); g.draw(path(7.5, 3.5, 3, 8, 7.5, 12.5)); }
                    case CHECK -> g.draw(path(3, 8.5, 6.5, 12, 13, 4.5));
                    case X -> { g.draw(new Line2D.Double(4, 4, 12, 12)); g.draw(new Line2D.Double(12, 4, 4, 12)); }
                    case FILE -> { g.draw(path(4, 1.8, 9.5, 1.8, 12.5, 4.8, 12.5, 14.2, 4, 14.2, 4, 1.8));
                        g.draw(path(9.5, 1.8, 9.5, 4.8, 12.5, 4.8)); }
                    case PLUS -> { g.draw(new Line2D.Double(8, 3, 8, 13)); g.draw(new Line2D.Double(3, 8, 13, 8)); }
                    case TRASH -> { g.draw(new Line2D.Double(2.5, 4, 13.5, 4)); g.draw(path(6, 4, 6, 2.2, 10, 2.2, 10, 4));
                        g.draw(path(4, 4, 4.8, 14, 11.2, 14, 12, 4)); }
                    case EDIT -> { g.draw(path(3, 13, 3.5, 10, 11, 2.5, 13.5, 5, 6, 12.5, 3, 13)); }
                    case BOLT -> g.fill(path(9.5, 1, 3, 9, 7.5, 9, 6.5, 15, 13, 7, 8.5, 7, 9.5, 1));
                    case RESET -> { g.draw(new Arc2D.Double(2.5, 2.5, 11, 11, 70, 290, Arc2D.OPEN));
                        g.fill(tri(9.5, 0.8, 13.5, 3.2, 9.6, 5.8)); }
                    case CHIP -> { g.draw(new RoundRectangle2D.Double(3.5, 3.5, 9, 9, 2, 2));
                        g.fill(new RoundRectangle2D.Double(6, 6, 4, 4, 1, 1));
                        for (int i = 0; i < 3; i++) { double p = 5.5 + i * 2.5;
                            g.draw(new Line2D.Double(p, 1, p, 3)); g.draw(new Line2D.Double(p, 13, p, 15));
                            g.draw(new Line2D.Double(1, p, 3, p)); g.draw(new Line2D.Double(13, p, 15, p)); } }
                }
                g.dispose();
            }
        };
    }

    private static Path2D tri(double x1, double y1, double x2, double y2, double x3, double y3) {
        Path2D p = new Path2D.Double();
        p.moveTo(x1, y1); p.lineTo(x2, y2); p.lineTo(x3, y3); p.closePath();
        return p;
    }

    private static Path2D path(double... xy) {
        Path2D p = new Path2D.Double();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        return p;
    }

    // =====================================================================================
    //  Buttons
    // =====================================================================================

    public enum Kind { PRIMARY, SECONDARY, GHOST, DANGER, SUCCESS }

    /** A rounded, painted button with hover and press feedback. */
    public static class Btn extends JButton {
        private final Kind kind;
        private boolean hover, press;

        public Btn(String text, Kind kind) { this(text, null, kind); }

        public Btn(String text, Glyph glyph, Kind kind) {
            super(text);
            this.kind = kind;
            setFont(Theme.BODY_B);
            setFocusPainted(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setForeground(kind == Kind.PRIMARY || kind == Kind.DANGER || kind == Kind.SUCCESS ? Color.WHITE : Theme.TEXT);
            setBorder(new EmptyBorder(9, text == null || text.isEmpty() ? 10 : 16, 9, text == null || text.isEmpty() ? 10 : 16));
            if (glyph != null) {
                setIcon(icon(glyph, 14, getForeground()));
                setIconTextGap(8);
            }
            addMouseListener(new MouseAdapter() {
                public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                public void mouseExited(MouseEvent e) { hover = false; press = false; repaint(); }
                public void mousePressed(MouseEvent e) { press = true; repaint(); }
                public void mouseReleased(MouseEvent e) { press = false; repaint(); }
            });
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            int w = getWidth(), h = getHeight();
            Color base = switch (kind) {
                case PRIMARY -> Theme.ACCENT_DARK;
                case DANGER -> new Color(0xDC4B4B);
                case SUCCESS -> new Color(0x16A375);
                case SECONDARY -> Theme.CARD_HI;
                case GHOST -> Theme.alpha(Theme.CARD_HI, 0);
            };
            if (!isEnabled()) base = Theme.mix(base, Theme.BG, 0.55);
            else if (press) base = Theme.mix(base, Color.BLACK, 0.18);
            else if (hover) base = kind == Kind.GHOST ? Theme.alpha(Theme.CARD_HI, 255) : Theme.mix(base, Color.WHITE, 0.10);
            RoundRectangle2D shape = new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 11, 11);
            if (kind == Kind.PRIMARY && isEnabled()) {
                g.setPaint(new GradientPaint(0, 0, Theme.mix(base, Theme.ACCENT, hover ? 0.7 : 0.45), 0, h, base));
            } else {
                g.setColor(base);
            }
            g.fill(shape);
            if (kind == Kind.SECONDARY || (kind == Kind.GHOST && hover)) {
                g.setColor(hover ? Theme.BORDER_HI : Theme.BORDER);
                g.draw(shape);
            }
            if (isFocusOwner()) {
                g.setColor(Theme.alpha(Theme.ACCENT, 160));
                g.setStroke(new BasicStroke(2f));
                g.draw(new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 11, 11));
            }
            g.dispose();
            super.paintComponent(g0);
        }
    }

    // =====================================================================================
    //  Cards and badges
    // =====================================================================================

    /** A rounded panel with an optional title, subtitle and header actions. */
    public static class Card extends JPanel {
        private Color fill = Theme.CARD;
        private Color accentStripe;
        private final JPanel body;
        private JPanel actions;

        public Card(String title, String subtitle) {
            super(new BorderLayout(0, 12));
            setOpaque(false);
            setBorder(new EmptyBorder(16, 18, 16, 18));
            if (title != null) {
                JPanel head = transparent(new BorderLayout());
                JPanel texts = transparent(new GridLayout(subtitle == null ? 1 : 2, 1, 0, 2));
                texts.add(label(title, Theme.H3, Theme.TEXT));
                if (subtitle != null) texts.add(label(subtitle, Theme.SMALL, Theme.MUTED));
                head.add(texts, BorderLayout.CENTER);
                actions = row(6);
                head.add(actions, BorderLayout.EAST);
                super.add(head, BorderLayout.NORTH);
            }
            body = transparent(new BorderLayout());
            super.add(body, BorderLayout.CENTER);
        }

        /*
         * Cards report a modest preferred width so grid layouts share space by weight instead of
         * falling back to minimum sizes when long text would make the row wider than the window.
         */
        @Override public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return isPreferredSizeSet() ? d : new Dimension(Math.min(d.width, 280), d.height);
        }

        @Override public Dimension getMinimumSize() { return new Dimension(120, super.getMinimumSize().height); }

        public Card setFill(Color c) { fill = c; repaint(); return this; }
        public Card setAccent(Color c) { accentStripe = c; repaint(); return this; }
        public JPanel body() { return body; }
        public Card content(Component c) { body.removeAll(); body.add(c, BorderLayout.CENTER); body.revalidate(); return this; }
        public Card action(Component c) { if (actions != null) actions.add(c); return this; }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            RoundRectangle2D r = new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, 16, 16);
            g.setColor(fill);
            g.fill(r);
            g.setColor(Theme.BORDER);
            g.draw(r);
            if (accentStripe != null) {
                g.setClip(r);
                g.setColor(accentStripe);
                g.fillRect(0, 0, 4, getHeight());
            }
            g.dispose();
        }
    }

    /** Paints a rounded "pill" with the given text, centered vertically at (x, cy). Returns its width. */
    public static int drawPill(Graphics2D g, String text, int x, int cy, Color color, boolean solid) {
        g.setFont(Theme.TINY_B);
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(text) + 16, h = 20;
        RoundRectangle2D r = new RoundRectangle2D.Double(x, cy - h / 2.0, w, h, h, h);
        g.setColor(solid ? color : Theme.alpha(color, 40));
        g.fill(r);
        if (!solid) {
            g.setColor(Theme.alpha(color, 110));
            g.draw(r);
        }
        g.setColor(solid ? Theme.BG : Theme.mix(color, Color.WHITE, 0.25));
        g.drawString(text, x + 8, cy + fm.getAscent() / 2 - 1);
        return w;
    }

    /** A small colored badge component. */
    public static JComponent badge(String text, Color color) {
        return new JComponent() {
            {
                setFont(Theme.TINY_B);
                FontMetrics fm = getFontMetrics(Theme.TINY_B);
                setPreferredSize(new Dimension(fm.stringWidth(text) + 18, 22));
                setToolTipText(null);
            }
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                drawPill(g, text, 1, getHeight() / 2, color, false);
                g.dispose();
            }
        };
    }

    /** Legend chip: a colored rounded square followed by text. */
    public static JComponent legend(String text, Color color) {
        JLabel l = label(text, Theme.SMALL, Theme.MUTED);
        l.setIcon(new Icon() {
            public int getIconWidth() { return 12; }
            public int getIconHeight() { return 12; }
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                g.setColor(color);
                g.fill(new RoundRectangle2D.Double(x, y, 12, 12, 4, 4));
                g.dispose();
            }
        });
        l.setIconTextGap(6);
        return l;
    }

    /** A big number with a caption, used for summary statistics. */
    public static JPanel stat(String caption, String value, Color color) {
        JPanel p = transparent(new BorderLayout(0, 2));
        JLabel v = label(value, Theme.sans(Font.BOLD, 22f), color);
        p.add(v, BorderLayout.CENTER);
        p.add(label(caption.toUpperCase(), Theme.TINY_B, Theme.MUTED), BorderLayout.SOUTH);
        return p;
    }

    // =====================================================================================
    //  Input fields
    // =====================================================================================

    /** A text field with a rounded border that turns red when invalid and indigo when focused. */
    public static class Field extends JTextField {
        private String placeholder = "";
        private boolean invalid;
        private String suffix;

        public Field(int columns) {
            super(columns);
            setOpaque(false);
            setFont(Theme.BODY);
            setForeground(Theme.TEXT);
            setCaretColor(Theme.TEXT);
            setSelectionColor(Theme.ACCENT_DARK);
            setSelectedTextColor(Color.WHITE);
            setBorder(new EmptyBorder(8, 11, 8, 11));
            addFocusListener(new FocusAdapter() {
                public void focusGained(FocusEvent e) { repaint(); selectAll(); }
                public void focusLost(FocusEvent e) { repaint(); }
            });
        }

        public Field placeholder(String p) { placeholder = p; repaint(); return this; }
        public Field suffix(String s) { suffix = s; setBorder(new EmptyBorder(8, 11, 8, 14 + getFontMetrics(Theme.SMALL).stringWidth(s))); return this; }
        public void setInvalid(boolean bad) { if (bad != invalid) { invalid = bad; repaint(); } }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            RoundRectangle2D r = new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, 10, 10);
            g.setColor(isEnabled() ? Theme.INPUT : Theme.mix(Theme.INPUT, Theme.CARD, 0.5));
            g.fill(r);
            Color border = invalid ? Theme.DANGER : isFocusOwner() ? Theme.ACCENT : Theme.BORDER;
            g.setColor(border);
            g.setStroke(new BasicStroke(isFocusOwner() || invalid ? 1.6f : 1f));
            g.draw(r);
            if (isFocusOwner()) {
                g.setColor(Theme.alpha(invalid ? Theme.DANGER : Theme.ACCENT, 45));
                g.setStroke(new BasicStroke(4f));
                g.draw(new RoundRectangle2D.Double(-1, -1, getWidth() + 1, getHeight() + 1, 12, 12));
            }
            if (getText().isEmpty() && !placeholder.isEmpty()) {
                g.setFont(getFont());
                g.setColor(Theme.DIM);
                Insets in = getInsets();
                FontMetrics fm = g.getFontMetrics();
                g.drawString(placeholder, in.left, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            }
            if (suffix != null) {
                g.setFont(Theme.SMALL);
                g.setColor(Theme.MUTED);
                FontMetrics fm = g.getFontMetrics();
                g.drawString(suffix, getWidth() - fm.stringWidth(suffix) - 11, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            }
            g.dispose();
            super.paintComponent(g0);
        }
    }

    /**
     * A labelled input with validation: a title, a hint, the field, and an error line.
     * The validator returns null when the text is valid, otherwise the message to show.
     */
    public static class Input extends JPanel {
        public final Field field;
        private final JLabel error;
        private final Function<String, String> validator;
        private boolean touched;
        private final List<Runnable> listeners = new ArrayList<>();

        public Input(String title, String hint, String placeholder, String suffix, Function<String, String> validator) {
            super(new BorderLayout(0, 5));
            setOpaque(false);
            this.validator = validator;
            JPanel head = transparent(new BorderLayout());
            head.add(label(title, Theme.BODY_B, Theme.TEXT), BorderLayout.NORTH);
            if (hint != null) head.add(label(hint, Theme.SMALL, Theme.MUTED), BorderLayout.SOUTH);
            add(head, BorderLayout.NORTH);
            field = new Field(8).placeholder(placeholder == null ? "" : placeholder);
            if (suffix != null) field.suffix(suffix);
            add(field, BorderLayout.CENTER);
            error = label(" ", Theme.SMALL, Theme.DANGER);
            add(error, BorderLayout.SOUTH);
            field.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { changed(); }
                public void removeUpdate(DocumentEvent e) { changed(); }
                public void changedUpdate(DocumentEvent e) { changed(); }
            });
            field.addFocusListener(new FocusAdapter() {
                public void focusLost(FocusEvent e) { touched = true; refresh(); }
            });
        }

        private void changed() {
            touched = true;
            refresh();
            listeners.forEach(Runnable::run);
        }

        public Input onChange(Runnable r) { listeners.add(r); return this; }

        /** Current validation message (null if valid). */
        public String problem() { return validator.apply(field.getText().trim()); }
        public boolean isValidValue() { return problem() == null; }
        public String text() { return field.getText().trim(); }
        public void setText(String t) { field.setText(t == null ? "" : t); touched = false; refresh(); }

        /** Shows the error even if the user has not typed yet (used when they press Next). */
        public void reveal() { touched = true; refresh(); }

        public void refresh() {
            String p = problem();
            boolean show = touched && p != null;
            field.setInvalid(show);
            error.setText(show ? p : " ");
        }
    }

    /** Validator for a whole number in [min, max]. Empty input is "required". */
    public static Function<String, String> intRule(int min, int max) {
        return t -> {
            if (t.isEmpty()) return "A value is required";
            try {
                long v = Long.parseLong(t);
                if (v < min) return "Must be at least " + min;
                if (v > max) return "Must be at most " + max;
                return null;
            } catch (NumberFormatException e) {
                return "Enter a whole number";
            }
        };
    }

    // =====================================================================================
    //  Scroll panes and dropdowns
    // =====================================================================================

    public static JScrollPane scroll(Component view) {
        JScrollPane sp = new JScrollPane(view);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUI(new SlimScrollBar());
        sp.getHorizontalScrollBar().setUI(new SlimScrollBar());
        sp.getVerticalScrollBar().setUnitIncrement(18);
        sp.getHorizontalScrollBar().setUnitIncrement(18);
        sp.getVerticalScrollBar().setOpaque(false);
        sp.getHorizontalScrollBar().setOpaque(false);
        sp.setCorner(JScrollPane.UPPER_RIGHT_CORNER, filler());
        sp.setCorner(JScrollPane.LOWER_RIGHT_CORNER, filler());
        sp.setCorner(JScrollPane.UPPER_LEFT_CORNER, filler());
        sp.setCorner(JScrollPane.LOWER_LEFT_CORNER, filler());
        return sp;
    }

    private static JComponent filler() {
        JPanel p = new JPanel();
        p.setOpaque(false);
        return p;
    }

    /** Thin rounded scroll bar without arrow buttons. */
    public static class SlimScrollBar extends BasicScrollBarUI {
        @Override protected void configureScrollBarColors() { thumbColor = Theme.BORDER_HI; trackColor = Theme.alpha(Theme.BG, 0); }
        @Override protected JButton createDecreaseButton(int o) { return zero(); }
        @Override protected JButton createIncreaseButton(int o) { return zero(); }
        private JButton zero() { JButton b = new JButton(); b.setPreferredSize(new Dimension(0, 0)); return b; }
        @Override public Dimension getPreferredSize(JComponent c) {
            return scrollbar.getOrientation() == JScrollBar.VERTICAL ? new Dimension(11, 0) : new Dimension(0, 11);
        }
        @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) { }
        @Override protected void paintThumb(Graphics g0, JComponent c, Rectangle r) {
            if (r.isEmpty()) return;
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            g.setColor(isThumbRollover() ? Theme.DIM : Theme.BORDER_HI);
            boolean v = scrollbar.getOrientation() == JScrollBar.VERTICAL;
            g.fill(v ? new RoundRectangle2D.Double(r.x + 3, r.y + 2, r.width - 6, r.height - 4, 6, 6)
                     : new RoundRectangle2D.Double(r.x + 2, r.y + 3, r.width - 4, r.height - 6, 6, 6));
            g.dispose();
        }
    }

    /** A dark rounded dropdown. */
    public static <T> JComboBox<T> combo(T[] items) {
        JComboBox<T> box = new JComboBox<>(items);
        box.setFont(Theme.BODY_B);
        box.setForeground(Theme.TEXT);
        box.setBackground(Theme.INPUT);
        box.setOpaque(false);
        box.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        box.setBorder(new EmptyBorder(0, 0, 0, 0));
        box.setUI(new BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                JButton b = new JButton() {
                    @Override protected void paintComponent(Graphics g0) {
                        Graphics2D g = (Graphics2D) g0.create();
                        Theme.smooth(g);
                        g.setColor(Theme.MUTED);
                        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        int cx = getWidth() / 2 - 4, cy = getHeight() / 2;
                        g.draw(path(cx - 4, cy - 2, cx, cy + 2, cx + 4, cy - 2));
                        g.dispose();
                    }
                };
                b.setBorder(BorderFactory.createEmptyBorder());
                b.setContentAreaFilled(false);
                b.setFocusPainted(false);
                b.setPreferredSize(new Dimension(34, 10));
                return b;
            }
            @Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) { }
            @Override public void paint(Graphics g0, JComponent c) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                RoundRectangle2D r = new RoundRectangle2D.Double(0.5, 0.5, c.getWidth() - 1, c.getHeight() - 1, 10, 10);
                g.setColor(Theme.INPUT);
                g.fill(r);
                g.setColor(comboBox.isPopupVisible() || comboBox.hasFocus() ? Theme.ACCENT : Theme.BORDER_HI);
                g.setStroke(new BasicStroke(1.4f));
                g.draw(r);
                g.dispose();
                super.paint(g0, c);
            }
        });
        box.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                    boolean sel, boolean focus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, sel, focus);
                l.setBorder(new EmptyBorder(9, 12, 9, 12));
                l.setFont(Theme.BODY_B);
                l.setOpaque(index >= 0);
                l.setBackground(sel ? Theme.ACCENT_DARK : Theme.CARD_HI);
                l.setForeground(Theme.TEXT);
                return l;
            }
        });
        return box;
    }

    // =====================================================================================
    //  Tables
    // =====================================================================================

    /** Column names + rows of text. Two grids of the same shape can be compared cell by cell. */
    public record Grid(String[] columns, List<String[]> rows) {
        public static Grid of(String... columns) { return new Grid(columns, new ArrayList<>()); }
        public Grid add(Object... cells) {
            String[] r = new String[cells.length];
            for (int i = 0; i < cells.length; i++) r[i] = cells[i] == null ? "-" : cells[i].toString();
            rows.add(r);
            return this;
        }
        public String cell(int r, int c) { return r < rows.size() && c < rows.get(r).length ? rows.get(r)[c] : null; }
    }

    /**
     * Dark table. Cells that differ from the previous cycle are highlighted in amber, status
     * columns are drawn as colored badges, and rows can be dimmed (e.g. free stations).
     */
    public static class Table extends JTable {
        private Grid grid = Grid.of();
        private Grid previous;
        private final java.util.Set<Integer> badgeColumns = new java.util.HashSet<>();
        private final java.util.Set<Integer> monoColumns = new java.util.HashSet<>();
        private Function<String[], Boolean> dimRow = r -> false;
        private Function<String[], Color> rowAccent = r -> null;

        private final AbstractTableModel model = new AbstractTableModel() {
            public int getRowCount() { return grid.rows().size(); }
            public int getColumnCount() { return grid.columns().length; }
            public String getColumnName(int c) { return grid.columns()[c]; }
            public Object getValueAt(int r, int c) { return grid.cell(r, c); }
        };

        public Table() {
            setModel(model);
            setOpaque(false);
            setBackground(Theme.CARD);
            setForeground(Theme.TEXT);
            setRowHeight(30);
            setShowGrid(false);
            setIntercellSpacing(new Dimension(0, 0));
            setFillsViewportHeight(true);
            setFocusable(false);
            setRowSelectionAllowed(false);
            setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
            JTableHeader h = getTableHeader();
            h.setReorderingAllowed(false);
            h.setResizingAllowed(true);
            h.setPreferredSize(new Dimension(10, 32));
            h.setDefaultRenderer(new HeaderRenderer());
            h.setBackground(Theme.CARD);
            h.setBorder(BorderFactory.createEmptyBorder());
            setDefaultRenderer(Object.class, new CellRenderer());
        }

        private int[] weights;

        /** Relative column widths (applied whenever the columns are rebuilt). */
        public Table widths(int... w) { weights = w; applyWidths(); return this; }

        private void applyWidths() {
            if (weights == null || getColumnModel().getColumnCount() != weights.length) return;
            for (int i = 0; i < weights.length; i++) getColumnModel().getColumn(i).setPreferredWidth(weights[i] * 20);
        }

        /** With weights, split the table's whole width by them (Swing would add the extra width almost evenly). */
        @Override public void doLayout() {
            int n = getColumnModel().getColumnCount();
            if (weights == null || n != weights.length || getTableHeader().getResizingColumn() != null) {
                super.doLayout();
                return;
            }
            int total = 0;
            for (int w : weights) total += w;
            int width = getWidth(), used = 0;
            for (int i = 0; i < n; i++) {
                int w = i == n - 1 ? width - used : width * weights[i] / total;
                getColumnModel().getColumn(i).setWidth(w);
                used += w;
            }
        }

        public Table badges(int... cols) { for (int c : cols) badgeColumns.add(c); return this; }
        public Table mono(int... cols) { for (int c : cols) monoColumns.add(c); return this; }
        public Table dimWhen(Function<String[], Boolean> f) { dimRow = f; return this; }
        public Table accentWhen(Function<String[], Color> f) { rowAccent = f; return this; }

        public void setGrid(Grid g, Grid prev) {
            boolean shape = g.columns().length != grid.columns().length;
            grid = g;
            previous = prev;
            if (shape) { model.fireTableStructureChanged(); applyWidths(); } else model.fireTableDataChanged();
        }

        public int preferredHeight() { return getRowHeight() * Math.max(1, grid.rows().size()) + 34; }

        // Tables stretch to the width they are given; never let their column sum push a page wider.
        @Override public Dimension getPreferredSize() { return new Dimension(120, super.getPreferredSize().height); }
        @Override public Dimension getMinimumSize() { return new Dimension(60, super.getPreferredSize().height); }

        @Override protected JTableHeader createDefaultTableHeader() {
            return new JTableHeader(columnModel) {
                @Override public Dimension getPreferredSize() { return new Dimension(120, 32); }
            };
        }

        /** Wraps the table in a scroll pane whose header matches the dark theme. */
        public JScrollPane inScroll() {
            JScrollPane sp = scroll(this);
            sp.setColumnHeaderView(getTableHeader());
            sp.getColumnHeader().setOpaque(false);
            return sp;
        }

        private boolean changed(int r, int c) {
            if (previous == null) return false;
            String now = grid.cell(r, c), before = previous.cell(r, c);
            return before != null && now != null && !now.equals(before);
        }

        private class HeaderRenderer extends DefaultTableCellRenderer {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, s, f, r, c);
                l.setText(v == null ? "" : v.toString().toUpperCase());
                l.setFont(Theme.TINY_B);
                l.setForeground(Theme.MUTED);
                l.setBackground(Theme.CARD);
                l.setOpaque(true);
                l.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER), new EmptyBorder(0, 10, 0, 10)));
                return l;
            }
        }

        private class CellRenderer extends DefaultTableCellRenderer {
            private boolean badge;
            private Color badgeColor;
            private boolean isChanged;
            private Color accent;
            private boolean first;

            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, false, false, r, c);
                String text = v == null ? "" : v.toString();
                String[] rowCells = grid.rows().get(r);
                boolean dim = dimRow.apply(rowCells);
                isChanged = changed(r, c);
                badge = badgeColumns.contains(c) && !text.equals("-") && !text.isEmpty();
                badgeColor = Theme.forStatus(text);
                accent = rowAccent.apply(rowCells);
                first = c == 0;
                l.setFont(monoColumns.contains(c) ? Theme.CODE_S : (c == 0 ? Theme.SMALL_B : Theme.SMALL));
                l.setForeground(dim ? Theme.DIM : isChanged ? Theme.CHANGED : Theme.TEXT);
                l.setBackground(r % 2 == 0 ? Theme.CARD : Theme.ROW_ALT);
                l.setOpaque(true);
                l.setBorder(new EmptyBorder(0, 10, 0, 10));
                l.setToolTipText(text.length() > 14 ? text : null);
                if (badge) l.setText("");
                return l;
            }

            @Override protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                if (isChanged) {
                    g.setColor(Theme.alpha(Theme.CHANGED, 28));
                    g.fillRect(0, 0, getWidth(), getHeight());
                }
                if (first && accent != null) {
                    g.setColor(accent);
                    g.fillRect(0, 4, 3, getHeight() - 8);
                }
                if (badge) {
                    String text = String.valueOf(getValueText());
                    drawPill(g, text, 8, getHeight() / 2, badgeColor, false);
                }
                g.dispose();
            }

            private Object valueText;
            private Object getValueText() { return valueText; }
            @Override protected void setValue(Object value) { valueText = value; super.setValue(value); }
        }
    }

    // =====================================================================================
    //  Segmented tabs
    // =====================================================================================

    /** A row of pill-shaped tabs switching between pages (CardLayout). */
    public static class Tabs extends JPanel {
        private final JPanel bar = row(4);
        private final CardLayout cards = new CardLayout();
        private final JPanel pages = transparent(cards);
        private final List<TabButton> buttons = new ArrayList<>();
        private Consumer<String> listener = s -> {};

        public Tabs() {
            super(new BorderLayout(0, 14));
            setOpaque(false);
            JPanel barWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)) {
                @Override protected void paintComponent(Graphics g0) {
                    Graphics2D g = (Graphics2D) g0.create();
                    Theme.smooth(g);
                    Dimension d = bar.getPreferredSize();
                    g.setColor(Theme.SIDEBAR);
                    g.fill(new RoundRectangle2D.Double(0, 0, d.width + 8, getHeight() - 1, 14, 14));
                    g.setColor(Theme.BORDER);
                    g.draw(new RoundRectangle2D.Double(0, 0, d.width + 8, getHeight() - 1, 14, 14));
                    g.dispose();
                }
            };
            barWrap.setOpaque(false);
            barWrap.setBorder(new EmptyBorder(4, 4, 4, 4));
            barWrap.add(bar);
            add(barWrap, BorderLayout.NORTH);
            add(pages, BorderLayout.CENTER);
        }

        public void onSelect(Consumer<String> l) { listener = l; }

        public void addTab(String name, Component page) {
            TabButton b = new TabButton(name);
            b.addActionListener(e -> select(name));
            buttons.add(b);
            bar.add(b);
            pages.add(page, name);
            if (buttons.size() == 1) b.selected = true;
        }

        public void select(String name) {
            for (TabButton b : buttons) { b.selected = b.getText().equals(name); b.repaint(); }
            cards.show(pages, name);
            listener.accept(name);
        }

        public String selected() {
            for (TabButton b : buttons) if (b.selected) return b.getText();
            return null;
        }

        private static class TabButton extends JButton {
            boolean selected, hover;
            TabButton(String text) {
                super(text);
                setFont(Theme.BODY_B);
                setFocusPainted(false);
                setContentAreaFilled(false);
                setBorderPainted(false);
                setOpaque(false);
                setBorder(new EmptyBorder(8, 18, 8, 18));
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new MouseAdapter() {
                    public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                    public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                });
            }
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                if (selected) {
                    g.setPaint(new GradientPaint(0, 0, Theme.mix(Theme.ACCENT_DARK, Theme.ACCENT, 0.5), 0, getHeight(), Theme.ACCENT_DARK));
                    g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 11, 11));
                } else if (hover) {
                    g.setColor(Theme.CARD_HI);
                    g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 11, 11));
                }
                setForeground(selected ? Color.WHITE : hover ? Theme.TEXT : Theme.MUTED);
                g.dispose();
                super.paintComponent(g0);
            }
        }
    }

    // =====================================================================================
    //  Misc
    // =====================================================================================

    /** A banner with an icon, used for info / warning / error messages. */
    public static JPanel banner(String html, Color color) {
        JPanel p = new JPanel(new BorderLayout(10, 0)) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                RoundRectangle2D r = new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, 12, 12);
                g.setColor(Theme.alpha(color, 26));
                g.fill(r);
                g.setColor(Theme.alpha(color, 90));
                g.draw(r);
                g.dispose();
            }
        };
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(10, 14, 10, 14));
        JLabel dot = new JLabel(new Icon() {
            public int getIconWidth() { return 10; }
            public int getIconHeight() { return 10; }
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                Theme.smooth(g);
                g.setColor(color);
                g.fillOval(x, y, 10, 10);
                g.dispose();
            }
        });
        dot.setVerticalAlignment(SwingConstants.TOP);
        dot.setBorder(new EmptyBorder(4, 0, 0, 0));
        p.add(dot, BorderLayout.WEST);
        p.add(text(html, Theme.SMALL, Theme.mix(color, Color.WHITE, 0.55)), BorderLayout.CENTER);
        return p;
    }

    /** Thin horizontal line. */
    public static JComponent divider() {
        JComponent c = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.BORDER);
                g.fillRect(0, getHeight() / 2, getWidth(), 1);
            }
        };
        c.setPreferredSize(new Dimension(10, 9));
        return c;
    }
}
