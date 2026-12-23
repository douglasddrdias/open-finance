/**
 * i18n Coverage Test
 *
 * Verifies that all English translation keys have corresponding French translations.
 * This test ensures translation parity across all 20 namespaces.
 *
 * Related: .spec/i18n-localization/tasks.md (Task 4.1.1)
 */

import { describe, it, expect } from 'vitest';
import { readFileSync, readdirSync } from 'fs';
import { join } from 'path';

const LOCALES_DIR = join(__dirname, '../../../public/locales');

/**
 * Recursively extracts all keys from a nested translation object
 */
function extractKeys(obj: Record<string, unknown>, prefix = ''): string[] {
  let keys: string[] = [];

  for (const [key, value] of Object.entries(obj)) {
    const fullKey = prefix ? `${prefix}.${key}` : key;

    if (value && typeof value === 'object' && !Array.isArray(value)) {
      keys = keys.concat(extractKeys(value as Record<string, unknown>, fullKey));
    } else {
      keys.push(fullKey);
    }
  }

  return keys;
}

/**
 * Loads and parses a translation JSON file
 */
function loadTranslations(locale: string, namespace: string): Record<string, unknown> {
  const filePath = join(LOCALES_DIR, locale, `${namespace}.json`);
  const content = readFileSync(filePath, 'utf-8');
  return JSON.parse(content);
}

/**
 * Gets all namespace files from a locale directory
 */
function getNamespaces(locale: string): string[] {
  const localeDir = join(LOCALES_DIR, locale);
  return readdirSync(localeDir)
    .filter(file => file.endsWith('.json'))
    .map(file => file.replace('.json', ''));
}

describe('i18n Translation Coverage', () => {
  const supportedLocales = ['en', 'fr', 'pt'];
  const translatedLocales = ['fr', 'pt'];

  it('should have English, French, and Portuguese locale directories', () => {
    supportedLocales.forEach(locale => {
      expect(() => readdirSync(join(LOCALES_DIR, locale))).not.toThrow();
    });
  });

  it('should have the same namespaces across all supported locales', () => {
    const enNamespaces = getNamespaces('en').sort();
    translatedLocales.forEach(locale => {
      expect(getNamespaces(locale).sort()).toEqual(enNamespaces);
    });
  });

  describe('Key Parity Across Locales', () => {
    const namespaces = getNamespaces('en');

    namespaces.forEach(namespace => {
      it(`should have matching keys in ${namespace}.json for all locales`, () => {
        const enTranslations = loadTranslations('en', namespace);
        const enKeys = extractKeys(enTranslations).sort();

        translatedLocales.forEach(locale => {
          const localizedTranslations = loadTranslations(locale, namespace);
          const localizedKeys = extractKeys(localizedTranslations).sort();

          const missing = enKeys.filter(key => !localizedKeys.includes(key));
          if (missing.length > 0) {
            console.error(`Missing ${locale} translations in ${namespace}:`, missing);
          }

          const extra = localizedKeys.filter(key => !enKeys.includes(key));
          if (extra.length > 0) {
            console.warn(`Extra ${locale} keys in ${namespace} (not in English):`, extra);
          }

          expect(missing, `Missing ${locale} keys in ${namespace}.json`).toEqual([]);
          expect(extra, `Extra ${locale} keys in ${namespace}.json`).toEqual([]);
        });
      });
    });
  });

  describe('Translation Value Validation', () => {
    const namespaces = getNamespaces('en');

    namespaces.forEach(namespace => {
      it(`should not have empty translation values in ${namespace}.json`, () => {
        supportedLocales.forEach(locale => {
          const translations = loadTranslations(locale, namespace);
          const keys = extractKeys(translations);

          keys.forEach(key => {
            const keyParts = key.split('.');
            let value: unknown = translations;

            for (const part of keyParts) {
              value = (value as Record<string, unknown>)[part];
            }

            expect(
              value,
              `Empty value for key "${key}" in ${locale}/${namespace}.json`
            ).toBeTruthy();

            if (typeof value === 'string') {
              expect(
                value.trim(),
                `Whitespace-only value for key "${key}" in ${locale}/${namespace}.json`
              ).not.toBe('');
            }
          });
        });
      });
    });
  });

  describe('Plural Key Convention', () => {
    const namespaces = getNamespaces('en');

    namespaces.forEach(namespace => {
      it(`should have matching plural keys in ${namespace}.json`, () => {
        const enTranslations = loadTranslations('en', namespace);
        const enKeys = extractKeys(enTranslations);
        const enPluralKeys = enKeys.filter(
          key => key.endsWith('_one') || key.endsWith('_other') || key.endsWith('_zero')
        );

        translatedLocales.forEach(locale => {
          const localizedTranslations = loadTranslations(locale, namespace);
          const localizedKeys = extractKeys(localizedTranslations);

          enPluralKeys.forEach(pluralKey => {
            expect(
              localizedKeys,
              `Missing plural key "${pluralKey}" in ${locale}/${namespace}.json`
            ).toContain(pluralKey);
          });
        });
      });
    });
  });

  describe('Interpolation Pattern Validation', () => {
    const namespaces = getNamespaces('en');

    namespaces.forEach(namespace => {
      it(`should preserve interpolation patterns in ${namespace}.json`, () => {
        const enTranslations = loadTranslations('en', namespace);
        const enKeys = extractKeys(enTranslations);

        translatedLocales.forEach(locale => {
          const localizedTranslations = loadTranslations(locale, namespace);

          enKeys.forEach(key => {
            const keyParts = key.split('.');
            let enValue: unknown = enTranslations;
            let localizedValue: unknown = localizedTranslations;

            for (const part of keyParts) {
              enValue = (enValue as Record<string, unknown>)[part];
              localizedValue = (localizedValue as Record<string, unknown>)?.[part];
            }

            if (typeof enValue === 'string' && typeof localizedValue === 'string') {
              const enPatterns = enValue.match(/\{\{?\w+\}?\}/g) || [];
              const localizedPatterns = localizedValue.match(/\{\{?\w+\}?\}/g) || [];

              const enVariables = enPatterns.map(p => p.replace(/[{}]/g, '')).sort();
              const localizedVariables = localizedPatterns.map(p => p.replace(/[{}]/g, '')).sort();

              expect(
                localizedVariables,
                `Interpolation mismatch for key "${key}" in ${locale}/${namespace}.json\nEN: ${enValue}\n${locale.toUpperCase()}: ${localizedValue}`
              ).toEqual(enVariables);
            }
          });
        });
      });
    });
  });
});
