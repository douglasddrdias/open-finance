import apiClient from '@/services/apiClient';
import type { BalanceForecastParams, BalanceForecastResponse } from '@/types/forecast';

export async function getBalanceForecast(
  params: BalanceForecastParams = {}
): Promise<BalanceForecastResponse> {
  const queryParams: Record<string, string | number | boolean> = {};
  if (params.days !== undefined) {
    queryParams.days = params.days;
  }
  if (params.accountId !== undefined) {
    queryParams.accountId = params.accountId;
  }
  if (params.includeCreditCards !== undefined) {
    queryParams.includeCreditCards = params.includeCreditCards;
  }
  const response = await apiClient.get<BalanceForecastResponse>('/forecast/balances', {
    params: queryParams,
  });
  return response.data;
}
