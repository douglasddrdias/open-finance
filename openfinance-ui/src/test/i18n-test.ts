/**
 * Test i18n Configuration
 *
 * This file configures i18next for testing by preloading all translation resources
 * instead of loading them from the file system, which may not be available in tests.
 */

import i18n from 'i18next';
import { initReactI18next } from 'react-i18next';

// Import all translation resources
import historyEn from '../../public/locales/en/history.json';
import historyFr from '../../public/locales/fr/history.json';
import commonEn from '../../public/locales/en/common.json';
import authEn from '../../public/locales/en/auth.json';
import navigationEn from '../../public/locales/en/navigation.json';
import dashboardEn from '../../public/locales/en/dashboard.json';
import accountsEn from '../../public/locales/en/accounts.json';
import creditCardsEn from '../../public/locales/en/creditCards.json';
import bankEn from '../../public/locales/en/bank.json';
import transactionsEn from '../../public/locales/en/transactions.json';
import assetsEn from '../../public/locales/en/assets.json';
import liabilitiesEn from '../../public/locales/en/liabilities.json';
import budgetsEn from '../../public/locales/en/budgets.json';
import forecastEn from '../../public/locales/en/forecast.json';
import categoriesEn from '../../public/locales/en/categories.json';
import currenciesEn from '../../public/locales/en/currencies.json';
import importEn from '../../public/locales/en/import.json';
import recurringEn from '../../public/locales/en/recurring.json';
import realEstateEn from '../../public/locales/en/realEstate.json';
import rulesEn from '../../public/locales/en/rules.json';
import backupEn from '../../public/locales/en/backup.json';
import settingsEn from '../../public/locales/en/settings.json';
import payeesEn from '../../public/locales/en/payees.json';
import institutionsEn from '../../public/locales/en/institutions.json';
import aiEn from '../../public/locales/en/ai.json';
import toolsEn from '../../public/locales/en/tools.json';
import errorsEn from '../../public/locales/en/errors.json';
import validationEn from '../../public/locales/en/validation.json';
import onboardingEn from '../../public/locales/en/onboarding.json';

import commonFr from '../../public/locales/fr/common.json';
import authFr from '../../public/locales/fr/auth.json';
import navigationFr from '../../public/locales/fr/navigation.json';
import dashboardFr from '../../public/locales/fr/dashboard.json';
import accountsFr from '../../public/locales/fr/accounts.json';
import creditCardsFr from '../../public/locales/fr/creditCards.json';
import bankFr from '../../public/locales/fr/bank.json';
import transactionsFr from '../../public/locales/fr/transactions.json';
import assetsFr from '../../public/locales/fr/assets.json';
import liabilitiesFr from '../../public/locales/fr/liabilities.json';
import budgetsFr from '../../public/locales/fr/budgets.json';
import forecastFr from '../../public/locales/fr/forecast.json';
import categoriesFr from '../../public/locales/fr/categories.json';
import currenciesFr from '../../public/locales/fr/currencies.json';
import importFr from '../../public/locales/fr/import.json';
import recurringFr from '../../public/locales/fr/recurring.json';
import realEstateFr from '../../public/locales/fr/realEstate.json';
import rulesFr from '../../public/locales/fr/rules.json';
import backupFr from '../../public/locales/fr/backup.json';
import settingsFr from '../../public/locales/fr/settings.json';
import payeesFr from '../../public/locales/fr/payees.json';
import institutionsFr from '../../public/locales/fr/institutions.json';
import aiFr from '../../public/locales/fr/ai.json';
import toolsFr from '../../public/locales/fr/tools.json';
import errorsFr from '../../public/locales/fr/errors.json';
import validationFr from '../../public/locales/fr/validation.json';
import onboardingFr from '../../public/locales/fr/onboarding.json';

import historyPt from '../../public/locales/pt/history.json';
import commonPt from '../../public/locales/pt/common.json';
import authPt from '../../public/locales/pt/auth.json';
import navigationPt from '../../public/locales/pt/navigation.json';
import dashboardPt from '../../public/locales/pt/dashboard.json';
import accountsPt from '../../public/locales/pt/accounts.json';
import creditCardsPt from '../../public/locales/pt/creditCards.json';
import bankPt from '../../public/locales/pt/bank.json';
import transactionsPt from '../../public/locales/pt/transactions.json';
import assetsPt from '../../public/locales/pt/assets.json';
import liabilitiesPt from '../../public/locales/pt/liabilities.json';
import budgetsPt from '../../public/locales/pt/budgets.json';
import forecastPt from '../../public/locales/pt/forecast.json';
import categoriesPt from '../../public/locales/pt/categories.json';
import currenciesPt from '../../public/locales/pt/currencies.json';
import importPt from '../../public/locales/pt/import.json';
import recurringPt from '../../public/locales/pt/recurring.json';
import realEstatePt from '../../public/locales/pt/realEstate.json';
import rulesPt from '../../public/locales/pt/rules.json';
import backupPt from '../../public/locales/pt/backup.json';
import settingsPt from '../../public/locales/pt/settings.json';
import payeesPt from '../../public/locales/pt/payees.json';
import institutionsPt from '../../public/locales/pt/institutions.json';
import aiPt from '../../public/locales/pt/ai.json';
import toolsPt from '../../public/locales/pt/tools.json';
import errorsPt from '../../public/locales/pt/errors.json';
import validationPt from '../../public/locales/pt/validation.json';
import onboardingPt from '../../public/locales/pt/onboarding.json';

// Initialize i18n with preloaded resources
i18n.use(initReactI18next).init({
  lng: 'en',
  fallbackLng: 'en',
  supportedLngs: ['en', 'fr', 'pt'],
  defaultNS: 'common',
  ns: [
    'history',
    'common',
    'auth',
    'navigation',
    'dashboard',
    'accounts',
    'bank',
    'transactions',
    'assets',
    'liabilities',
    'budgets',
    'forecast',
    'categories',
    'currencies',
    'import',
    'recurring',
    'realEstate',
    'rules',
    'backup',
    'settings',
    'payees',
    'institutions',
    'ai',
    'tools',
    'errors',
    'validation',
    'onboarding',
  ],
  resources: {
    en: {
      history: historyEn,
      common: commonEn,
      auth: authEn,
      navigation: navigationEn,
      dashboard: dashboardEn,
      accounts: accountsEn,
      creditCards: creditCardsEn,
      bank: bankEn,
      transactions: transactionsEn,
      assets: assetsEn,
      liabilities: liabilitiesEn,
      budgets: budgetsEn,
      forecast: forecastEn,
      categories: categoriesEn,
      currencies: currenciesEn,
      import: importEn,
      recurring: recurringEn,
      realEstate: realEstateEn,
      rules: rulesEn,
      backup: backupEn,
      settings: settingsEn,
      payees: payeesEn,
      institutions: institutionsEn,
      ai: aiEn,
      tools: toolsEn,
      errors: errorsEn,
      validation: validationEn,
      onboarding: onboardingEn,
    },
    fr: {
      history: historyFr,
      common: commonFr,
      auth: authFr,
      navigation: navigationFr,
      dashboard: dashboardFr,
      accounts: accountsFr,
      creditCards: creditCardsFr,
      bank: bankFr,
      transactions: transactionsFr,
      assets: assetsFr,
      liabilities: liabilitiesFr,
      budgets: budgetsFr,
      forecast: forecastFr,
      categories: categoriesFr,
      currencies: currenciesFr,
      import: importFr,
      recurring: recurringFr,
      realEstate: realEstateFr,
      rules: rulesFr,
      backup: backupFr,
      settings: settingsFr,
      payees: payeesFr,
      institutions: institutionsFr,
      ai: aiFr,
      tools: toolsFr,
      errors: errorsFr,
      validation: validationFr,
      onboarding: onboardingFr,
    },
    pt: {
      history: historyPt,
      common: commonPt,
      auth: authPt,
      navigation: navigationPt,
      dashboard: dashboardPt,
      accounts: accountsPt,
      creditCards: creditCardsPt,
      bank: bankPt,
      transactions: transactionsPt,
      assets: assetsPt,
      liabilities: liabilitiesPt,
      budgets: budgetsPt,
      forecast: forecastPt,
      categories: categoriesPt,
      currencies: currenciesPt,
      import: importPt,
      recurring: recurringPt,
      realEstate: realEstatePt,
      rules: rulesPt,
      backup: backupPt,
      settings: settingsPt,
      payees: payeesPt,
      institutions: institutionsPt,
      ai: aiPt,
      tools: toolsPt,
      errors: errorsPt,
      validation: validationPt,
      onboarding: onboardingPt,
    },
  },
  interpolation: {
    escapeValue: false,
  },
  showSupportNotice: false,
  react: {
    useSuspense: false,
  },
  // Ensure synchronous initialization so that isInitialized=true before any
  // other module (e.g. src/i18n.ts via apiClient) can call init() again on
  // the same singleton and overwrite our inline test resources with the HTTP
  // backend (which has no server in the test environment).
  initImmediate: false,
});

export default i18n;
