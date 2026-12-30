import type { ReactNode } from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { screen } from '@testing-library/react';
import { mockAuthentication, renderWithProviders } from '@/test/test-utils';
import BalanceForecastCard from '@/components/dashboard/BalanceForecastCard';

const mockUseBalanceForecast = vi.fn();

vi.mock('@/hooks/useBalanceForecast', () => ({
  useBalanceForecast: () => mockUseBalanceForecast(),
}));

vi.mock('recharts', async () => {
  const actual = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: ReactNode }) => (
      <div style={{ width: 400, height: 160 }}>{children}</div>
    ),
  };
});

describe('BalanceForecastCard', () => {
  beforeEach(() => {
    mockAuthentication();
    vi.clearAllMocks();
  });

  it('renders projected summary, negative warning, and link to /forecast', () => {
    mockUseBalanceForecast.mockReturnValue({
      data: {
        currency: 'BRL',
        baseCurrency: 'BRL',
        startDate: '2026-01-15',
        endDate: '2026-04-15',
        days: 90,
        includeCreditCards: true,
        creditCardsApplied: true,
        startingBalance: 1000,
        endingBalance: 1500,
        netChange: 500,
        netChangePercentage: 50,
        lowestBalance: -100,
        lowestBalanceDate: '2026-01-20',
        totalInflows: 1000,
        totalOutflows: 500,
        totalCreditCardOutflows: 0,
        hasNegativeBalance: true,
        includedAccounts: [],
        points: [
          {
            date: '2026-01-15',
            balance: 1000,
            inflow: 0,
            outflow: 0,
            creditCardOutflow: 0,
            eventCount: 0,
          },
          {
            date: '2026-04-15',
            balance: 1500,
            inflow: 500,
            outflow: 0,
            creditCardOutflow: 0,
            eventCount: 1,
          },
        ],
        events: [],
      },
      isLoading: false,
      error: null,
    });

    renderWithProviders(<BalanceForecastCard currency="BRL" />);

    expect(screen.getByText('Balance Forecast')).toBeInTheDocument();
    expect(screen.getByText('Negative balance risk')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /View full forecast/i })).toHaveAttribute(
      'href',
      '/forecast'
    );
  });

  it('renders error message when forecast query fails', () => {
    mockUseBalanceForecast.mockReturnValue({
      data: undefined,
      isLoading: false,
      error: new Error('network error'),
    });

    renderWithProviders(<BalanceForecastCard currency="BRL" />);

    expect(screen.getByText('Could not load balance forecast')).toBeInTheDocument();
  });
});
