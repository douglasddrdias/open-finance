import { useQuery } from '@tanstack/react-query';
import { getBalanceForecast } from '@/services/forecastService';
import type { BalanceForecastParams, BalanceForecastResponse } from '@/types/forecast';

export const forecastKeys = {
  all: ['forecast'] as const,
  balances: (params: BalanceForecastParams) => [...forecastKeys.all, 'balances', params] as const,
};

export function useBalanceForecast(params: BalanceForecastParams = {}, enabled = true) {
  return useQuery<BalanceForecastResponse>({
    queryKey: forecastKeys.balances(params),
    queryFn: () => getBalanceForecast(params),
    enabled,
    staleTime: 1000 * 60 * 2,
  });
}
