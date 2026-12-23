package org.openfinance.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Test that verifies all i18n message keys in English files have corresponding translations in
 * French and Portuguese (Brazil). This ensures translation completeness and prevents missing
 * translations at runtime.
 */
class MessageKeyCoverageTest {

    @Test
    void shouldHaveAllMessagesKeysInFrench() throws IOException {
        assertLocaleHasAllKeys("i18n/messages.properties", "i18n/messages_fr.properties");
    }

    @Test
    void shouldHaveAllMessagesKeysInPortuguese() throws IOException {
        assertLocaleHasAllKeys("i18n/messages.properties", "i18n/messages_pt.properties");
    }

    @Test
    void shouldHaveAllValidationKeysInFrench() throws IOException {
        assertLocaleHasAllKeys("ValidationMessages.properties", "ValidationMessages_fr.properties");
    }

    @Test
    void shouldHaveAllValidationKeysInPortuguese() throws IOException {
        assertLocaleHasAllKeys("ValidationMessages.properties", "ValidationMessages_pt.properties");
    }

    @Test
    void shouldHaveNoExtraKeysInFrench() throws IOException {
        assertLocaleHasNoExtraKeys("i18n/messages.properties", "i18n/messages_fr.properties");
    }

    @Test
    void shouldHaveNoExtraKeysInPortuguese() throws IOException {
        assertLocaleHasNoExtraKeys("i18n/messages.properties", "i18n/messages_pt.properties");
    }

    @Test
    void shouldHaveNoExtraValidationKeysInFrench() throws IOException {
        assertLocaleHasNoExtraKeys(
                "ValidationMessages.properties", "ValidationMessages_fr.properties");
    }

    @Test
    void shouldHaveNoExtraValidationKeysInPortuguese() throws IOException {
        assertLocaleHasNoExtraKeys(
                "ValidationMessages.properties", "ValidationMessages_pt.properties");
    }

    @Test
    void shouldNotHaveEmptyTranslations() throws IOException {
        assertNoEmptyTranslations("i18n/messages_fr.properties");
        assertNoEmptyTranslations("i18n/messages_pt.properties");
    }

    @Test
    void shouldNotHaveEmptyValidationTranslations() throws IOException {
        assertNoEmptyTranslations("ValidationMessages_fr.properties");
        assertNoEmptyTranslations("ValidationMessages_pt.properties");
    }

    private void assertLocaleHasAllKeys(String basePath, String localePath) throws IOException {
        Properties base = loadProperties(basePath);
        Properties localized = loadProperties(localePath);

        Set<String> missing = new HashSet<>(base.stringPropertyNames());
        missing.removeAll(localized.stringPropertyNames());

        assertThat(missing)
                .withFailMessage(
                        "The following %d keys exist in %s but are missing in %s:%n%s",
                        missing.size(), basePath, localePath, formatKeyList(missing))
                .isEmpty();
    }

    private void assertLocaleHasNoExtraKeys(String basePath, String localePath) throws IOException {
        Properties base = loadProperties(basePath);
        Properties localized = loadProperties(localePath);

        Set<String> extra = new HashSet<>(localized.stringPropertyNames());
        extra.removeAll(base.stringPropertyNames());

        assertThat(extra)
                .withFailMessage(
                        "The following %d keys exist in %s but are missing in %s:%n%s",
                        extra.size(), localePath, basePath, formatKeyList(extra))
                .isEmpty();
    }

    private void assertNoEmptyTranslations(String localePath) throws IOException {
        Properties localized = loadProperties(localePath);

        Set<String> emptyKeys =
                localized.stringPropertyNames().stream()
                        .filter(
                                key -> {
                                    String value = localized.getProperty(key);
                                    return value == null || value.trim().isEmpty();
                                })
                        .collect(Collectors.toSet());

        assertThat(emptyKeys)
                .withFailMessage(
                        "The following %d keys have empty translations in %s:%n%s",
                        emptyKeys.size(), localePath, formatKeyList(emptyKeys))
                .isEmpty();
    }

    /** Helper method to load properties from classpath */
    private Properties loadProperties(String resourcePath) throws IOException {
        Properties properties = new Properties();
        ClassPathResource resource = new ClassPathResource(resourcePath);

        try (InputStream inputStream = resource.getInputStream()) {
            properties.load(inputStream);
        }

        return properties;
    }

    /** Helper method to format a set of keys as a readable list */
    private String formatKeyList(Set<String> keys) {
        if (keys.isEmpty()) {
            return "(none)";
        }

        return keys.stream().sorted().map(key -> "  - " + key).collect(Collectors.joining("\n"));
    }
}
