package com.sellerdesk.invoice.service;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.openpdf.text.Chunk;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Font;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.LayoutProcessor;
import org.springframework.stereotype.Component;

/**
 * The bundled Noto fonts (docs/modules/INVOICE.md §4) and turning text into font runs.
 *
 * <p><b>Bangla shaping.</b> OpenPDF places one glyph per character unless its
 * {@link LayoutProcessor} is on. With it, text is laid out by {@code java.awt.font} (HarfBuzz
 * inside the JDK), so conjuncts ({@code ক্ষ}), pre-base vowel signs ({@code কি}) and reph
 * ({@code র্ক}) come out right. {@code setWriteActualText} also stores the original characters, so
 * copy and text extraction return the real text, not glyph ids.
 *
 * <p>The fonts are loaded <b>once per JVM</b> (static holder): {@link LayoutProcessor} keeps its
 * fonts in a static map, and loading them again for every Spring test context would only waste
 * memory. A missing or broken font file fails application startup, not the first print.
 */
@Component
public class InvoiceFonts {

    private static final String DIR = "fonts/";
    private static volatile Loaded loaded;

    /** Text style of one piece of text. */
    public record Style(float size, boolean bold, Color color) {

        public static Style of(float size) {
            return new Style(size, false, Color.BLACK);
        }

        public static Style bold(float size) {
            return new Style(size, true, Color.BLACK);
        }

        public Style withColor(Color c) {
            return new Style(size, bold, c);
        }
    }

    private record Loaded(BaseFont latin, BaseFont latinBold, BaseFont bengali, BaseFont bengaliBold) {
    }

    private final Loaded fonts;

    public InvoiceFonts() {
        this.fonts = load();
    }

    /**
     * Text as a phrase of runs: Bengali characters in Noto Sans Bengali, everything else in Noto
     * Sans. Spaces stay in the current run, so a word is never split between fonts (that would
     * break shaping). Control characters become spaces; {@code null} is empty.
     */
    public Phrase phrase(String text, Style style) {
        Phrase phrase = new Phrase();
        phrase.setLeading(style.size() * 1.35f);
        String clean = text == null ? "" : text.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ");
        Font latin = new Font(style.bold() ? fonts.latinBold() : fonts.latin(), style.size(), Font.NORMAL, style.color());
        Font bengali = new Font(style.bold() ? fonts.bengaliBold() : fonts.bengali(), style.size(), Font.NORMAL, style.color());
        StringBuilder run = new StringBuilder();
        Font current = null;
        for (int i = 0; i < clean.length(); ) {
            int cp = clean.codePointAt(i);
            Font wanted = Character.isWhitespace(cp) && current != null ? current : pick(cp, latin, bengali);
            if (current != null && wanted != current) {
                phrase.add(new Chunk(run.toString(), current));
                run.setLength(0);
            }
            current = wanted;
            run.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        if (current != null) {
            phrase.add(new Chunk(run.toString(), current));
        }
        return phrase;
    }

    /** Bengali script (and the joiners and dandas used with it) → Bengali font, if it has the glyph. */
    private static Font pick(int cp, Font latin, Font bengali) {
        boolean bengaliScript = (cp >= 0x0980 && cp <= 0x09FF) || cp == 0x200C || cp == 0x200D || cp == 0x0964
                || cp == 0x0965 || cp == 0x25CC;
        Font first = bengaliScript ? bengali : latin;
        Font second = bengaliScript ? latin : bengali;
        if (first.getBaseFont().charExists(cp) || !second.getBaseFont().charExists(cp)) {
            return first;
        }
        return second;
    }

    // ==== Loading ========================================================================

    static Loaded load() {
        Loaded l = loaded;
        if (l != null) {
            return l;
        }
        synchronized (InvoiceFonts.class) {
            if (loaded == null) {
                if (!LayoutProcessor.isEnabled()) {
                    LayoutProcessor.enableKernLiga();
                    LayoutProcessor.setWriteActualText();
                }
                try {
                    // LayoutProcessor needs real files (java.awt.Font reads from a path); the jar's
                    // resources are copied to a private temp directory once.
                    Path dir = Files.createTempDirectory("sellerdesk-fonts");
                    dir.toFile().deleteOnExit();
                    loaded = new Loaded(font(dir, "NotoSans-Regular.ttf"), font(dir, "NotoSans-Bold.ttf"),
                            font(dir, "NotoSansBengali-Regular.ttf"), font(dir, "NotoSansBengali-Bold.ttf"));
                } catch (IOException e) {
                    throw new UncheckedIOException("PDF fonts could not be loaded", e);
                }
            }
            return loaded;
        }
    }

    private static BaseFont font(Path dir, String name) throws IOException {
        Path file = dir.resolve(name);
        try (InputStream in = InvoiceFonts.class.getClassLoader().getResourceAsStream(DIR + name)) {
            if (in == null) {
                throw new IOException("Font missing from the classpath: " + DIR + name);
            }
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        file.toFile().deleteOnExit();
        try {
            // IDENTITY_H + EMBEDDED: Unicode text, and only the used glyphs go into each PDF.
            BaseFont font = BaseFont.createFont(file.toString(), BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
            LayoutProcessor.loadFont(font, file.toString());
            return font;
        } catch (DocumentException e) {
            throw new IOException("Font not usable: " + name, e);
        }
    }
}
