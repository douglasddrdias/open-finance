import type { Transaction } from '@/types/transaction';

export type CreditCardStatementStatus =
  | 'OPEN'
  | 'CLOSED'
  | 'PARTIALLY_PAID'
  | 'PAID'
  | 'OVERDUE';

export interface CreditCardStatementSummary {
  id: number | null;
  accountId: number;
  referenceMonth: string; // YYYY-MM
  periodStart: string;
  periodEnd: string;
  closingDate: string;
  dueDate: string;
  status: CreditCardStatementStatus;
  purchasesTotal: number;
  creditsTotal: number;
  statementTotal: number;
  declaredTotal: number | null;
  paidAmount: number;
  remainingAmount: number;
  projectedInstallmentsTotal: number;
  projectedTotal: number;
  transactionCount: number;
  projectedInstallmentCount: number;
  futureCycle: boolean;
}

export interface CreditCardOverview {
  accountId: number;
  accountName: string;
  accountNumber: string | null;
  currency: string;
  institutionName: string | null;
  currentBalance: number;
  creditLimit: number | null;
  currentDebt: number;
  committedFutureInstallments: number;
  usedLimit: number;
  availableLimit: number | null;
  utilizationPercent: number | null;
  statementClosingDay: number | null;
  statementDueDay: number | null;
  bestPurchaseDate: string | null;
  currentStatement: CreditCardStatementSummary;
}

export interface ProjectedInstallment {
  sourceTransactionId: number;
  installmentGroupId: string;
  referenceMonth: string;
  originalPurchaseDate: string;
  payee: string | null;
  description: string | null;
  categoryName: string | null;
  amount: number;
  currency: string;
  installmentNumber: number;
  installmentTotal: number;
  tags: string | null;
}

export interface CreditCardStatementPayment {
  id: number;
  statementId: number;
  transactionId: number;
  amountApplied: number;
  paymentDate: string | null;
  description: string | null;
  sourceAccountName: string | null;
  createdAt: string;
}

export interface CreditCardStatementDetail {
  summary: CreditCardStatementSummary;
  transactions: Transaction[];
  projectedInstallments: ProjectedInstallment[];
  payments: CreditCardStatementPayment[];
}

export interface InstallmentCommitmentMonth {
  referenceMonth: string;
  totalAmount: number;
  installmentCount: number;
}

export interface PayCreditCardStatementRequest {
  sourceAccountId: number;
  amount: number;
  paymentDate: string;
  notes?: string;
}

export interface LinkStatementPaymentRequest {
  transactionId: number;
  amountApplied: number;
}
