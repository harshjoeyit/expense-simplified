package io.github.harshjoeyit.core.parse;

import io.github.harshjoeyit.core.model.StatementType;
import io.github.harshjoeyit.settings.model.AppSettingKey;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class PdfPasswordResolver {

    private static final DateTimeFormatter DDMM = DateTimeFormatter.ofPattern("ddMM");
    private static final Pattern TRAILING_FOUR_DIGITS = Pattern.compile("(\\d{4})$");

    @FunctionalInterface
    public interface PdfPasswordRule {
        Optional<String> generate(PdfPasswordContext context);
    }

    private static final PdfPasswordRule FIRST4_UPPER_PLUS_DDMM = ctx ->
            ctx.first4Letters().flatMap(p -> Optional.ofNullable(ctx.dob())
                    .map(d -> p.toUpperCase(Locale.ROOT) + d.format(DDMM)));

    private static final PdfPasswordRule FIRST4_LOWER_PLUS_DDMM = ctx ->
            ctx.first4Letters().flatMap(p -> Optional.ofNullable(ctx.dob())
                    .map(d -> p.toLowerCase(Locale.ROOT) + d.format(DDMM)));

    private static final PdfPasswordRule FIRST4_UPPER_PLUS_LAST4 = ctx ->
            ctx.first4Letters().flatMap(p -> Optional.ofNullable(ctx.last4Digits())
                    .map(last4 -> p.toUpperCase(Locale.ROOT) + last4));

    private static final Map<StatementType, List<PdfPasswordRule>> RULES_BY_TYPE = buildRules();

    private static Map<StatementType, List<PdfPasswordRule>> buildRules() {
        Map<StatementType, List<PdfPasswordRule>> map = new EnumMap<>(StatementType.class);
        map.put(StatementType.HDFC_CC, List.of(FIRST4_UPPER_PLUS_DDMM, FIRST4_UPPER_PLUS_LAST4, FIRST4_LOWER_PLUS_DDMM));
        map.put(StatementType.BOB_ACC, List.of(FIRST4_LOWER_PLUS_DDMM, FIRST4_UPPER_PLUS_DDMM));
        map.put(StatementType.ICICI_CC, List.of(FIRST4_LOWER_PLUS_DDMM, FIRST4_UPPER_PLUS_DDMM));
        map.put(StatementType.HDFC_ACC, List.of(FIRST4_UPPER_PLUS_DDMM, FIRST4_LOWER_PLUS_DDMM));
        return map;
    }

    public List<String> resolveCandidates(StatementType statementType, String userName, String dobRaw, String maskedNum) {
        LocalDate dob = parseDobSafely(dobRaw);
        String last4 = extractLast4(maskedNum);
        PdfPasswordContext context = new PdfPasswordContext(userName, dob, last4);

        List<PdfPasswordRule> rules = statementType != null
                ? RULES_BY_TYPE.getOrDefault(statementType, List.of())
                : List.of();

        Set<String> candidates = new LinkedHashSet<>();
        for (PdfPasswordRule rule : rules) {
            rule.generate(context).ifPresent(candidates::add);
        }
        return List.copyOf(candidates);
    }

    private static LocalDate parseDobSafely(String dobRaw) {
        if (dobRaw == null || dobRaw.isBlank()) {
            return null;
        }
        try {
            return AppSettingKey.parseDob(dobRaw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String extractLast4(String maskedNum) {
        if (maskedNum == null || maskedNum.isBlank()) {
            return null;
        }
        Matcher matcher = TRAILING_FOUR_DIGITS.matcher(maskedNum.trim());
        return matcher.find() ? matcher.group(1) : null;
    }
}
