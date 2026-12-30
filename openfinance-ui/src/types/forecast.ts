export type BalanceForecastSourceType =
  | 'RECURRING_INCOME'
  | 'RECURRING_EXPENSE'
  | 'RECURRING_TRANSFER_IN'
  | 'RECURRING_TRANSFER_OUT'
  | 'CREDIT_CARD_STATEMENT';

export type ForecastHorizonDays = 30 | 90 | 180 | 365;

export interface BalanceForecastAccountSummary {
  id: number;
  name: string;
  type: string;
  currency: string;
  currentBalance: number;
  currentBalanceInBaseCurrency: number;
}

export interface BalanceForecastEvent {
  date: string;
  sourceType: BalanceForecastSourceType;
  title: string;
  accountId: number;
  accountName: string;
  amount: number;
  currency: string;
  amountInBaseCurrency: number;
  balanceAfter: number;
  recurringTransactionId?: number | null;
  statementReferenceMonth?: string | null;
}

export interface BalanceForecastPoint {
  date: string;
  balance: number;
  inflow: number;
  outflow: number;
  creditCardOutflow: number;
  eventCount: number;
}

export interface BalanceForecastResponse {
  currency: string;
  baseCurrency: string;
  startDate: string;
  endDate: string;
  days: number;
  accountId?: number | null;
  includeCreditCards: boolean;
  creditCardsApplied: boolean;
  startingBalance: number;
  endingBalance: number;
  netChange: number;
  netChangePercentage: number;
  lowestBalance: number;
  lowestBalanceDate: string;
  totalInflows: number;
  totalOutflows: number;
  totalCreditCardOutflows: number;
  hasNegativeBalance: boolean;
  includedAccounts: BalanceForecastAccountSummary[];
  points: BalanceForecastPoint[];
  events: BalanceForecastEvent[];
}

export interface BalanceForecastParams {
  days?: number;
  accountId?: number;
  includeCreditCards?: boolean;
}
