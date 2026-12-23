package dev.hossam.reporthub.ingestion.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import org.springframework.modulith.NamedInterface;

/**
 * One cell as a file reader hands it over, before any template rule is applied. A reader never
 * guesses: CSV cells and xlsx string cells are {@link Text}; xlsx number cells keep the exact text
 * of the sheet XML ({@link Numeric}); xlsx numbers with a date format become {@link ExcelDate}.
 * {@code null} in a row means "no cell here", which counts as empty.
 */
@NamedInterface("rows")
public sealed interface RawCell {

    static RawCell text(String text) {
        return new Text(text);
    }

    static RawCell numeric(String xmlValue) {
        return new Numeric(xmlValue);
    }

    static RawCell date(LocalDate date) {
        return new ExcelDate(date);
    }

    /** What the user typed or sees, for error messages; never {@code null}. */
    String display();

    record Text(String text) implements RawCell {
        public Text {
            text = text == null ? "" : text;
        }

        @Override
        public String display() {
            return text;
        }
    }

    /**
     * @param xmlValue a double as Excel writes it, e.g. {@code 23.399999999999999} or {@code 1E-3}
     */
    record Numeric(String xmlValue) implements RawCell {
        public Numeric {
            Objects.requireNonNull(xmlValue, "xmlValue");
        }

        /** The shortest decimal that is this double, e.g. 23.4; empty if it isn't a number. */
        public Optional<BigDecimal> decimal() {
            try {
                double d = Double.parseDouble(xmlValue.strip());
                return Double.isFinite(d) ? Optional.of(BigDecimal.valueOf(d)) : Optional.empty();
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }

        @Override
        public String display() {
            return decimal().map(CellParser::plain).orElse(xmlValue);
        }
    }

    /** A date-formatted xlsx number; a date-time keeps only its date (Excel has no time zone). */
    record ExcelDate(LocalDate date) implements RawCell {
        public ExcelDate {
            Objects.requireNonNull(date, "date");
        }

        @Override
        public String display() {
            return date.toString();
        }
    }
}
