package gui;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Graphics2D;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;

/**
 * One place for every color and font of the GUI (M6), so the whole application looks consistent.
 * The palette is a dark "slate" theme with an indigo accent; each kind of pipeline activity has
 * its own color, used the same way in the timing diagram, the legends and the tables.
 */
public final class Theme {
    private Theme() {}

    // ---------- Surfaces ----------
    public static final Color BG = new Color(0x0B1120);
    public static final Color SIDEBAR = new Color(0x0E1528);
    public static final Color CARD = new Color(0x141D30);
    public static final Color CARD_HI = new Color(0x1A2540);
    public static final Color INPUT = new Color(0x0F172A);
    public static final Color BORDER = new Color(0x253150);
    public static final Color BORDER_HI = new Color(0x34436A);
    public static final Color ROW_ALT = new Color(0x172036);

    // ---------- Text ----------
    public static final Color TEXT = new Color(0xE6EAF2);
    public static final Color MUTED = new Color(0x93A0B8);
    public static final Color DIM = new Color(0x5D6A86);

    // ---------- Accents and status ----------
    public static final Color ACCENT = new Color(0x7C83FF);
    public static final Color ACCENT_DARK = new Color(0x5B61E0);
    public static final Color CYAN = new Color(0x22D3EE);
    public static final Color SUCCESS = new Color(0x34D399);
    public static final Color WARN = new Color(0xFBBF24);
    public static final Color DANGER = new Color(0xF87171);
    public static final Color CHANGED = new Color(0xFBBF24);

    // ---------- Activity colors (timing diagram, legends, badges) ----------
    public static final Color C_FETCH = new Color(0x60A5FA);    // IF / Issue
    public static final Color C_DECODE = new Color(0xA78BFA);   // ID
    public static final Color C_INT = new Color(0xFB923C);      // integer EX
    public static final Color C_ADD = new Color(0xFACC15);      // FP add / sub
    public static final Color C_MUL = new Color(0xF472B6);      // FP multiply
    public static final Color C_DIV = new Color(0xFB7185);      // FP divide
    public static final Color C_MEM = new Color(0x2DD4BF);      // memory access
    public static final Color C_WB = new Color(0x34D399);       // write back / CDB
    public static final Color C_STALL = new Color(0xEF4444);    // stall
    public static final Color C_FLUSH = new Color(0x64748B);    // flushed
    public static final Color C_BRANCH = new Color(0xC084FC);   // branch resolution

    // ---------- Fonts ----------
    public static final String SANS = pick("Segoe UI", "Inter", "Helvetica Neue", "Arial", "SansSerif");
    public static final String MONO = pick("Cascadia Mono", "Cascadia Code", "JetBrains Mono", "Consolas", "Monospaced");

    public static Font sans(int style, float size) { return new Font(SANS, style, 1).deriveFont(size); }
    public static Font mono(int style, float size) { return new Font(MONO, style, 1).deriveFont(size); }

    public static final Font H1 = sans(Font.BOLD, 26f);
    public static final Font H2 = sans(Font.BOLD, 19f);
    public static final Font H3 = sans(Font.BOLD, 15f);
    public static final Font BODY = sans(Font.PLAIN, 13.5f);
    public static final Font BODY_B = sans(Font.BOLD, 13.5f);
    public static final Font SMALL = sans(Font.PLAIN, 12f);
    public static final Font SMALL_B = sans(Font.BOLD, 12f);
    public static final Font TINY_B = sans(Font.BOLD, 10.5f);
    public static final Font CODE = mono(Font.PLAIN, 13.5f);
    public static final Font CODE_B = mono(Font.BOLD, 13f);
    public static final Font CODE_S = mono(Font.PLAIN, 12f);

    private static String pick(String... names) {
        Set<String> installed = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String n : names) if (installed.contains(n)) return n;
        return names[names.length - 1];
    }

    /** Color with transparency (0-255). */
    public static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }

    /** Mixes two colors; t = 0 gives a, t = 1 gives b. */
    public static Color mix(Color a, Color b, double t) {
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    public static void smooth(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    /** Color of a timing-diagram label such as "IF", "A2", "M1", "MEM", "WB", "Stall", "IS", "EX3". */
    public static Color forStage(String label) {
        if (label == null || label.isEmpty()) return DIM;
        String l = label.toUpperCase();
        if (l.equals("IF") || l.equals("IS")) return C_FETCH;
        if (l.equals("ID")) return C_DECODE;
        if (l.equals("MEM")) return C_MEM;
        if (l.equals("WB")) return C_WB;
        if (l.startsWith("STALL")) return C_STALL;
        if (l.startsWith("BR")) return C_BRANCH;
        if (l.matches("A\\d+")) return C_ADD;
        if (l.matches("M\\d+")) return C_MUL;
        if (l.matches("D\\d+")) return C_DIV;
        if (l.startsWith("EX")) return C_INT;
        return ACCENT;
    }

    /** Color for a status word shown as a badge (FREE, BUSY, EXECUTING, COMPLETED, FLUSHED...). */
    public static Color forStatus(String status) {
        if (status == null) return DIM;
        String s = status.toUpperCase();
        if (s.contains("FLUSH")) return C_FLUSH;
        if (s.equals("FREE") || s.equals("-") || s.isEmpty() || s.equals("EMPTY")) return DIM;
        if (s.contains("COMPLETE") || s.equals("DONE") || s.contains("HIT") || s.equals("READY")) return SUCCESS;
        if (s.contains("CDB")) return C_WB;
        if (s.contains("EXEC")) return C_ADD;
        if (s.contains("MEMORY")) return C_MEM;
        if (s.contains("MISS") || s.contains("STALL")) return DANGER;
        if (s.contains("QUEUE")) return C_DECODE;
        if (s.contains("WAIT")) return C_FETCH;
        if (s.contains("BUSY")) return C_INT;
        return ACCENT;
    }

    /** Applies the dark palette to the standard Swing components (dialogs, tooltips, menus, text fields). */
    public static void install() {
        try {
            UIManager.setLookAndFeel("javax.swing.plaf.metal.MetalLookAndFeel");
        } catch (Exception ignored) {
            // Metal is always available; ignore just in case.
        }
        UIManager.put("swing.boldMetal", Boolean.FALSE);
        Object[][] colors = {
                {"Panel.background", BG}, {"OptionPane.background", CARD}, {"OptionPane.messageForeground", TEXT},
                {"Label.foreground", TEXT}, {"ToolTip.background", CARD_HI}, {"ToolTip.foreground", TEXT},
                {"TextField.background", INPUT}, {"TextField.foreground", TEXT}, {"TextField.caretForeground", TEXT},
                {"TextField.selectionBackground", ACCENT_DARK}, {"TextField.selectionForeground", Color.WHITE},
                {"TextArea.background", INPUT}, {"TextArea.foreground", TEXT}, {"TextPane.background", INPUT},
                {"TextPane.foreground", TEXT}, {"TextPane.caretForeground", TEXT},
                {"TextPane.selectionBackground", ACCENT_DARK},
                {"ComboBox.background", INPUT}, {"ComboBox.foreground", TEXT},
                {"ComboBox.selectionBackground", ACCENT_DARK}, {"ComboBox.selectionForeground", Color.WHITE},
                {"List.background", CARD_HI}, {"List.foreground", TEXT},
                {"List.selectionBackground", ACCENT_DARK}, {"List.selectionForeground", Color.WHITE},
                {"ScrollPane.background", BG}, {"Viewport.background", BG},
                {"Table.background", CARD}, {"Table.foreground", TEXT}, {"TableHeader.background", CARD},
                {"Button.background", CARD_HI}, {"Button.foreground", TEXT},
                {"CheckBox.background", CARD}, {"CheckBox.foreground", TEXT},
                {"Slider.background", CARD}, {"PopupMenu.background", CARD_HI},
                {"MenuItem.background", CARD_HI}, {"MenuItem.foreground", TEXT},
                {"Separator.foreground", BORDER},
                {"FileChooser.background", CARD}, {"control", CARD}, {"text", TEXT},
        };
        for (Object[] c : colors) UIManager.put(c[0], new ColorUIResource((Color) c[1]));
        UIManager.put("ToolTip.font", new FontUIResource(SMALL));
        UIManager.put("ToolTip.border", javax.swing.BorderFactory.createCompoundBorder(
                javax.swing.BorderFactory.createLineBorder(BORDER_HI),
                javax.swing.BorderFactory.createEmptyBorder(6, 9, 6, 9)));
        for (String key : new String[]{"Label.font", "Button.font", "TextField.font", "ComboBox.font",
                "List.font", "Table.font", "OptionPane.messageFont", "OptionPane.buttonFont", "CheckBox.font"}) {
            UIManager.put(key, new FontUIResource(BODY));
        }
        javax.swing.ToolTipManager.sharedInstance().setInitialDelay(250);
        javax.swing.ToolTipManager.sharedInstance().setDismissDelay(20000);
    }
}
