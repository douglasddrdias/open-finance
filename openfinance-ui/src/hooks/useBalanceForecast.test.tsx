import type { ReactNode } from 'react';
import { renderHook, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import apiClient from '@/services/apiClient';
import { useBalanceForecast } from '@/hooks/useBalanceForecast';
import type { BalanceForecastResponse } from '@/types/forecast';

vi.mock('@/services/apiClient');

const mockedApiClient = vi.mocked(apiClient);

const sampleForecast: BalanceForecastResponse = {
  currency: 'BRL',
  baseCurrency: 'BRL',
  startDate: '2026-01-15',
  endDate: '2026-04-15',
  days: 90,
  accountId: null,
  includeCreditCards: true,
  creditCardsApplied: true,
  startingBalance: 2000,
  endingBalance: 3500,
  netChange: 1500,
  netChangePercentage: 75,
  lowestBalance: 1800,
  lowestBalanceDate: '2026-01-20',
  totalInflows: 3000,
  totalOutflows: 1000,
  totalCreditCardOutflows: 500,
  hasNegativeBalance: false,
  includedAccounts: [],
  points: [],
  events: [],
};

function createWrapper() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
  );
}

describe('useBalanceForecast', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('fetches balance forecast with default empty params', async () => {
    mockedApiClient.get.mockResolvedValueOnce({ data: sampleForecast });

    const { result } = renderHook(() => useBalanceForecast(), {
      wrapper: createWrapper(),
    });

    await waitFor(() => expect(result.current.isSuccess).toBe(true));

    expect(mockedApiClient.get).toHaveBeenCalledWith('/forecast/balances', { params: {} });
    expect(result.current.data).toEqual(sampleForecast);
  });

  it('passes days, accountId, and includeCreditCards query params', async () => {
    mockedApiClient.get.mockResolvedValueOnce({ data: sampleForecast });

    const { result } = renderHook(
      () => useBalanceForecast({ days: 180, accountId: 5, includeCreditCards: false }),
      { wrapper: createWrapper() }
    );

    await waitFor(() => expect(result.current.isSuccess).toBe(true));

    expect(mockedApiClient.get).toHaveBeenCalledWith('/forecast/balances', {
      params: { days: 180, accountId: 5, includeCreditCards: false },
    });
  });

  it('does not fetch when enabled is false', () => {
    renderHook(() => useBalanceForecast({ days: 30 }, false), {
      wrapper: createWrapper(),
    });

    expect(mockedApiClient.get).not.toHaveBeenCalled();
  });
});
