import { describe, it, expect, beforeEach, vi } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import { renderWithProviders, mockAuthentication } from '@/test/test-utils';
import CreditCardsPage from '@/pages/CreditCardsPage';
import { creditCardService } from '@/services/creditCardService';

vi.mock('@/services/creditCardService', () => ({
  creditCardService: {
    listCards: vi.fn(),
    listStatements: vi.fn(),
    getStatementDetail: vi.fn(),
    getMonthlyCommitments: vi.fn(),
    ensureStatement: vi.fn(),
    closeStatement: vi.fn(),
    reopenStatement: vi.fn(),
    payStatement: vi.fn(),
    linkPayment: vi.fn(),
    unlinkPayment: vi.fn(),
    findCandidatePayments: vi.fn(),
  },
}));

describe('CreditCardsPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockAuthentication();
  });

  it('renders card limit overview, real transactions, and projected installments', async () => {
    vi.mocked(creditCardService.listCards).mockResolvedValue([
      {
        accountId: 2,
        accountName: 'Itaú Black',
        accountNumber: '4893',
        currency: 'BRL',
        institutionName: 'Itaú',
        currentBalance: -2053.34,
        creditLimit: 10000,
        currentDebt: 2053.34,
        committedFutureInstallments: 500,
        usedLimit: 2553.34,
        availableLimit: 7446.66,
        utilizationPercent: 25.53,
        statementClosingDay: 10,
        statementDueDay: 17,
        bestPurchaseDate: '2027-01-11',
        currentStatement: {
          id: 1,
          accountId: 2,
          referenceMonth: '2027-01',
          periodStart: '2026-12-11',
          periodEnd: '2027-01-10',
          closingDate: '2027-01-10',
          dueDate: '2027-01-17',
          status: 'OPEN',
          purchasesTotal: 2053.34,
          creditsTotal: 0,
          statementTotal: 2053.34,
          declaredTotal: 2053.34,
          paidAmount: 0,
          remainingAmount: 2053.34,
          projectedInstallmentsTotal: 176.49,
          projectedTotal: 2229.83,
          transactionCount: 1,
          projectedInstallmentCount: 1,
          futureCycle: false,
        },
      },
    ]);

    vi.mocked(creditCardService.listStatements).mockResolvedValue([]);
    vi.mocked(creditCardService.getMonthlyCommitments).mockResolvedValue([
      { referenceMonth: '2027-02', totalAmount: 176.49, installmentCount: 1 },
    ]);
    vi.mocked(creditCardService.getStatementDetail).mockResolvedValue({
      summary: {
        id: 1,
        accountId: 2,
        referenceMonth: '2027-01',
        periodStart: '2026-12-11',
        periodEnd: '2027-01-10',
        closingDate: '2027-01-10',
        dueDate: '2027-01-17',
        status: 'OPEN',
        purchasesTotal: 2053.34,
        creditsTotal: 0,
        statementTotal: 2053.34,
        declaredTotal: 2053.34,
        paidAmount: 0,
        remainingAmount: 2053.34,
        projectedInstallmentsTotal: 176.49,
        projectedTotal: 2229.83,
        transactionCount: 1,
        projectedInstallmentCount: 1,
        futureCycle: false,
      },
      transactions: [
        {
          id: 10,
          userId: 1,
          accountId: 2,
          type: 'EXPENSE',
          amount: 66.92,
          currency: 'BRL',
          date: '2026-12-22',
          payee: 'Ifoodcom Agencia',
          description: 'Ifoodcom Agencia',
          isReconciled: false,
          isDeleted: false,
          createdAt: '2026-12-22T10:00:00',
        },
      ],
      projectedInstallments: [
        {
          sourceTransactionId: 11,
          installmentGroupId: 'grp-1',
          referenceMonth: '2027-01',
          originalPurchaseDate: '2026-12-02',
          payee: 'Santa Cruz Acabamentos',
          description: 'Santa Cruz Acabamentos',
          categoryName: 'Shopping',
          amount: 176.49,
          currency: 'BRL',
          installmentNumber: 3,
          installmentTotal: 8,
          tags: 'parcelado',
        },
      ],
      payments: [],
    });

    renderWithProviders(<CreditCardsPage />);

    await waitFor(() => {
      expect(screen.getByText(/Itaú Black/)).toBeInTheDocument();
    });

    expect(await screen.findByText('Ifoodcom Agencia')).toBeInTheDocument();
    expect(screen.getByText('Santa Cruz Acabamentos')).toBeInTheDocument();
    expect(screen.getByText('2027-02')).toBeInTheDocument();
  });
});
