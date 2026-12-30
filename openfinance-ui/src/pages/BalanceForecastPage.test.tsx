import type { ReactNode } from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { mockAuthentication, renderWithProviders } from '@/test/test-utils';
import BalanceForecastPage from '@/pages/BalanceForecastPage';
import type { BalanceForecastParams, BalanceForecastResponse } from '@/types/forecast';

const mockUseBalanceForecast = vi.fn<(params?: BalanceForecastParams) => unknown>();
const mockUseAccounts = vi.fn();

vi.mock('@/hooks/useBalanceForecast', () => ({
  useBalanceForecast: (params?: BalanceForecastParams) => mockUseBalanceForecast(params),
}));

vi.mock('@/hooks/useAccounts', () => ({
  useAccounts: () => mockUseAccounts(),
}));

vi.mock('recharts', async () => {
  const actual = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: ReactNode }) => (
      <div style={{ width: 600, height: 300 }}>{children}</div>
    ),
  };
});

const baseForecast: BalanceForecastResponse = {
  currency: 'BRL',
  baseCurrency: 'BRL',
  startDate: '2026-01-15',
  endDate: '2026-04-15',
  days: 90,
  accountId: null,
  includeCreditCards: true,
  creditCardsApplied: true,
  startingBalance: 2000,
  endingBalance: 3200,
  netChange: 1200,
  netChangePercentage: 60,
  lowestBalance: -300,
  lowestBalanceDate: '2026-01-25',
  totalInflows: 3000,
  totalOutflows: 1200,
  totalCreditCardOutflows: 600,
  hasNegativeBalance: true,
  includedAccounts: [
    {
      id: 1,
      name: 'Main Checking',
      type: 'CHECKING',
      currency: 'BRL',
      currentBalance: 2000,
      currentBalanceInBaseCurrency: 2000,
    },
  ],
  points: [
    {
      date: '2026-01-15',
      balance: 2000,
      inflow: 0,
      outflow: 0,
      creditCardOutflow: 0,
      eventCount: 0,
    },
    {
      date: '2026-01-25',
      balance: -300,
      inflow: 0,
      outflow: 1200,
      creditCardOutflow: 600,
      eventCount: 2,
    },
    {
      date: '2026-02-01',
      balance: 3200,
      inflow: 3000,
      outflow: 0,
      creditCardOutflow: 0,
      eventCount: 1,
    },
  ],
  events: [
    {
      date: '2026-01-25',
      sourceType: 'RECURRING_EXPENSE',
      title: 'Rent',
      accountId: 1,
      accountName: 'Main Checking',
      amount: -1200,
      currency: 'BRL',
      amountInBaseCurrency: -1200,
      balanceAfter: 800,
      recurringTransactionId: 11,
    },
    {
      date: '2026-01-25',
      sourceType: 'CREDIT_CARD_STATEMENT',
      title: 'Visa (2026-01)',
      accountId: 2,
      accountName: 'Visa',
      amount: -600,
      currency: 'BRL',
      amountInBaseCurrency: -600,
      balanceAfter: -300,
      statementReferenceMonth: '2026-01',
    },
    {
      date: '2026-02-01',
      sourceType: 'RECURRING_INCOME',
      title: 'Salary',
      accountId: 1,
      accountName: 'Main Checking',
      amount: 3000,
      currency: 'BRL',
      amountInBaseCurrency: 3000,
      balanceAfter: 3200,
      recurringTransactionId: 10,
    },
  ],
};

describe('BalanceForecastPage', () => {
  beforeEach(() => {
    mockAuthentication();
    vi.clearAllMocks();
    mockUseAccounts.mockReturnValue({
      data: [
        { id: 1, name: 'Main Checking', type: 'CHECKING', currency: 'BRL', isActive: true },
        { id: 2, name: 'Visa', type: 'CREDIT_CARD', currency: 'BRL', isActive: true },
        { id: 3, name: 'Brokerage', type: 'INVESTMENT', currency: 'BRL', isActive: true },
      ],
    });
    mockUseBalanceForecast.mockReturnValue({
      data: baseForecast,
      isLoading: false,
      error: null,
      refetch: vi.fn(),
    });
  });

  it('renders KPIs, negative balance alert, and upcoming events', () => {
    renderWithProviders(<BalanceForecastPage />);

    expect(screen.getByRole('heading', { name: 'Balance Forecast' })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('Projected negative balance');
    expect(screen.getByText('Rent')).toBeInTheDocument();
    expect(screen.getByText('Visa (2026-01)')).toBeInTheDocument();
    expect(screen.getByText('Salary')).toBeInTheDocument();
  });

  it('filters account dropdown to cash accounts and disables credit card toggle on single account', async () => {
    const user = userEvent.setup();
    renderWithProviders(<BalanceForecastPage />);

    const accountSelect = screen.getByLabelText('Account');
    expect(screen.getByRole('option', { name: 'Main Checking' })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'Visa' })).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'Brokerage' })).not.toBeInTheDocument();

    await user.selectOptions(accountSelect, '1');

    expect(mockUseBalanceForecast).toHaveBeenLastCalledWith({
      days: 90,
      accountId: 1,
      includeCreditCards: true,
    });
    expect(screen.getByRole('checkbox', { name: 'Include credit card bills' })).toBeDisabled();
    expect(
      screen.getByText(/Credit card bills are included only in the consolidated cash view/i)
    ).toBeInTheDocument();
  });

  it('updates horizon and filters events by source type', async () => {
    const user = userEvent.setup();
    renderWithProviders(<BalanceForecastPage />);

    await user.click(screen.getByRole('button', { name: '6m' }));
    expect(mockUseBalanceForecast).toHaveBeenLastCalledWith({
      days: 180,
      accountId: undefined,
      includeCreditCards: true,
    });

    await user.click(screen.getByRole('button', { name: 'Credit cards' }));
    expect(screen.getByText('Visa (2026-01)')).toBeInTheDocument();
    expect(screen.queryByText('Salary')).not.toBeInTheDocument();
    expect(screen.queryByText('Rent')).not.toBeInTheDocument();
  });

  it('shows empty state links when there are no projected events', () => {
    mockUseBalanceForecast.mockReturnValue({
      data: { ...baseForecast, hasNegativeBalance: false, events: [] },
      isLoading: false,
      error: null,
      refetch: vi.fn(),
    });

    renderWithProviders(<BalanceForecastPage />);

    expect(screen.getByText('No upcoming events projected')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Manage recurring transactions' })).toHaveAttribute(
      'href',
      '/recurring-transactions'
    );
  });
});
