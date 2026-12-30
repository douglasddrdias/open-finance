import { useMemo } from 'react';
import { Link } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  AreaChart,
  Area,
  ResponsiveContainer,
  ReferenceLine,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { AlertTriangle, ArrowRight, LineChart as LineChartIcon } from 'lucide-react';
import { useBalanceForecast } from '@/hooks/useBalanceForecast';
import { useFormatCurrency } from '@/hooks/useFormatCurrency';
import { useDateFormatter } from '@/hooks/useDateFormatter';
import { useVisibility } from '@/context/VisibilityContext';
import { HelpTooltip } from '@/components/ui/HelpTooltip';
import { ROUTES } from '@/constants/routes';
import { formatPercentage } from '@/utils/format';

interface BalanceForecastCardProps {
  currency?: string;
}

interface MiniTooltipProps {
  active?: boolean;
  payload?: { payload: { date: string; balance: number } }[];
  formatCurrency: (amount: number, currency: string) => string;
  formatDate: (date: string) => string;
  currency: string;
}

function MiniTooltip({ active, payload, formatCurrency, formatDate, currency }: MiniTooltipProps) {
  if (!active || !payload?.length) {
    return null;
  }
  const point = payload[0].payload;
  return (
    <div className="bg-surface-elevated border border-border rounded-lg px-2.5 py-1.5 shadow-lg text-xs">
      <p className="text-text-secondary">{formatDate(point.date)}</p>
      <p className="font-mono font-semibold text-text-primary">
        {formatCurrency(point.balance, currency)}
      </p>
    </div>
  );
}

export default function BalanceForecastCard({ currency }: BalanceForecastCardProps) {
  const { t } = useTranslation('dashboard');
  const { isAmountsVisible } = useVisibility();
  const { format: formatCurrency, formatCompact } = useFormatCurrency();
  const { date: formatDate } = useDateFormatter();
  const { data: forecast, isLoading, error } = useBalanceForecast({
    days: 90,
    includeCreditCards: true,
  });

  const resolvedCurrency = forecast?.currency || currency || 'USD';
  const strokeColor = forecast?.hasNegativeBalance ? '#ef4444' : '#f59e0b';

  const chartData = useMemo(() => forecast?.points ?? [], [forecast?.points]);

  const maskAmount = (amount: number) =>
    isAmountsVisible ? formatCurrency(amount, resolvedCurrency) : '••••••';

  return (
    <div className="bg-surface border border-border rounded-xl p-5 flex flex-col h-full">
      <div className="flex items-start justify-between gap-2 mb-3">
        <div className="flex items-center gap-2 min-w-0">
          <span className="flex size-8 shrink-0 items-center justify-center rounded-lg bg-amber-500/10 text-amber-500">
            <LineChartIcon className="size-4" />
          </span>
          <div className="min-w-0 flex items-center gap-1.5">
            <h3 className="text-sm font-semibold text-text-primary truncate">
              {t('balanceForecast.title')}
            </h3>
            <HelpTooltip
              label={t('balanceForecast.title')}
              text={t('balanceForecast.tooltip')}
            />
          </div>
        </div>
        <Link
          to={ROUTES.FORECAST}
          className="inline-flex items-center gap-1 text-xs font-medium text-primary hover:underline shrink-0"
        >
          {t('balanceForecast.viewDetails')}
          <ArrowRight className="size-3.5" />
        </Link>
      </div>

      {isLoading ? (
        <div className="flex-1 flex items-center justify-center text-sm text-text-secondary animate-pulse">
          ...
        </div>
      ) : error ? (
        <div className="flex-1 flex items-center justify-center text-sm text-text-secondary">
          {t('balanceForecast.error')}
        </div>
      ) : !forecast || chartData.length === 0 ? (
        <div className="flex-1 flex items-center justify-center text-sm text-text-secondary">
          {t('balanceForecast.noData')}
        </div>
      ) : (
        <>
          <div className="flex flex-wrap items-end justify-between gap-3 mb-3">
            <div>
              <p className="text-xs text-text-secondary">{t('balanceForecast.projectedIn90Days')}</p>
              <p className="text-xl font-bold font-mono text-text-primary">
                {maskAmount(forecast.endingBalance)}
              </p>
              <p
                className={`text-xs font-medium ${
                  forecast.netChange >= 0 ? 'text-green-500' : 'text-red-500'
                }`}
              >
                {forecast.netChange >= 0 ? '+' : ''}
                {maskAmount(forecast.netChange)} ({forecast.netChange >= 0 ? '+' : ''}
                {formatPercentage(forecast.netChangePercentage)})
              </p>
            </div>
            <div className="text-right">
              <p className="text-xs text-text-secondary">{t('balanceForecast.lowestBalance')}</p>
              <p
                className={`text-sm font-semibold font-mono ${
                  forecast.hasNegativeBalance ? 'text-red-500' : 'text-text-primary'
                }`}
              >
                {maskAmount(forecast.lowestBalance)}
              </p>
              <p className="text-xs text-text-secondary">
                {t('balanceForecast.onDate', { date: formatDate(forecast.lowestBalanceDate) })}
              </p>
            </div>
          </div>

          {forecast.hasNegativeBalance && (
            <div className="mb-2 inline-flex items-center gap-1.5 rounded-md bg-red-500/10 px-2.5 py-1 text-xs font-medium text-red-500 w-fit">
              <AlertTriangle className="size-3.5" />
              {t('balanceForecast.negativeAlert')}
            </div>
          )}

          <div className="flex-1 min-h-[120px] w-full">
            <ResponsiveContainer width="100%" height="100%">
              <AreaChart data={chartData} margin={{ top: 6, right: 6, left: 0, bottom: 0 }}>
                <defs>
                  <linearGradient id="balanceForecastCardGrad" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%" stopColor={strokeColor} stopOpacity={0.25} />
                    <stop offset="95%" stopColor={strokeColor} stopOpacity={0.0} />
                  </linearGradient>
                </defs>
                <XAxis dataKey="date" hide />
                <YAxis
                  hide
                  domain={['auto', 'auto']}
                  tickFormatter={val => formatCompact(val, resolvedCurrency)}
                />
                {forecast.hasNegativeBalance && (
                  <ReferenceLine y={0} stroke="#ef4444" strokeDasharray="4 4" />
                )}
                <Tooltip
                  content={
                    <MiniTooltip
                      formatCurrency={(amt, curr) =>
                        isAmountsVisible ? formatCurrency(amt, curr) : '••••••'
                      }
                      formatDate={formatDate}
                      currency={resolvedCurrency}
                    />
                  }
                />
                <Area
                  type="monotone"
                  dataKey="balance"
                  stroke={strokeColor}
                  strokeWidth={2}
                  fill="url(#balanceForecastCardGrad)"
                  isAnimationActive={false}
                />
              </AreaChart>
            </ResponsiveContainer>
          </div>
        </>
      )}
    </div>
  );
}
