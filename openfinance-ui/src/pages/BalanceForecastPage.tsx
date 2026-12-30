import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  AreaChart,
  Area,
  CartesianGrid,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import {
  AlertTriangle,
  ArrowDownLeft,
  ArrowLeftRight,
  ArrowUpRight,
  CreditCard,
  Info,
  LineChart as LineChartIcon,
  RefreshCw,
} from 'lucide-react';
import { PageHeader } from '@/components/layout/PageHeader';
import { Button } from '@/components/ui/Button';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { useAccounts } from '@/hooks/useAccounts';
import { useBalanceForecast } from '@/hooks/useBalanceForecast';
import { useFormatCurrency } from '@/hooks/useFormatCurrency';
import { useDateFormatter } from '@/hooks/useDateFormatter';
import { useVisibility } from '@/context/VisibilityContext';
import { ROUTES } from '@/constants/routes';
import { cn } from '@/lib/utils';
import { formatPercentage } from '@/utils/format';
import type {
  BalanceForecastPoint,
  BalanceForecastSourceType,
  ForecastHorizonDays,
} from '@/types/forecast';

const HORIZON_OPTIONS: ForecastHorizonDays[] = [30, 90, 180, 365];
const CASH_ACCOUNT_TYPES = new Set(['CHECKING', 'SAVINGS', 'CASH', 'OTHER']);

type EventFilter = 'ALL' | 'INCOME' | 'EXPENSE' | 'CREDIT_CARD';

interface ForecastTooltipProps {
  active?: boolean;
  payload?: { payload: BalanceForecastPoint }[];
  currency: string;
  isAmountsVisible: boolean;
  formatCurrency: (amount: number, currency: string) => string;
  formatDate: (date: string) => string;
  labels: {
    balance: string;
    inflows: string;
    outflows: string;
    creditCards: string;
    events: string;
  };
}

function ForecastChartTooltip({
  active,
  payload,
  currency,
  isAmountsVisible,
  formatCurrency,
  formatDate,
  labels,
}: ForecastTooltipProps) {
  if (!active || !payload?.length) {
    return null;
  }
  const point = payload[0].payload;
  const display = (value: number) => (isAmountsVisible ? formatCurrency(value, currency) : '••••••');
  return (
    <div className="bg-surface-elevated border border-border rounded-lg p-3 shadow-lg text-xs space-y-1">
      <p className="font-semibold text-text-primary">{formatDate(point.date)}</p>
      <div className="flex items-center justify-between gap-4">
        <span className="text-text-secondary">{labels.balance}</span>
        <span
          className={cn(
            'font-mono font-semibold',
            point.balance < 0 ? 'text-red-500' : 'text-text-primary'
          )}
        >
          {display(point.balance)}
        </span>
      </div>
      {point.inflow > 0 && (
        <div className="flex items-center justify-between gap-4 text-green-500">
          <span>{labels.inflows}</span>
          <span className="font-mono">+{display(point.inflow)}</span>
        </div>
      )}
      {point.outflow > 0 && (
        <div className="flex items-center justify-between gap-4 text-red-400">
          <span>{labels.outflows}</span>
          <span className="font-mono">-{display(point.outflow)}</span>
        </div>
      )}
      {point.creditCardOutflow > 0 && (
        <div className="flex items-center justify-between gap-4 text-amber-500">
          <span>{labels.creditCards}</span>
          <span className="font-mono">-{display(point.creditCardOutflow)}</span>
        </div>
      )}
      {point.eventCount > 0 && (
        <div className="flex items-center justify-between gap-4 pt-1 border-t border-border text-text-secondary">
          <span>{labels.events}</span>
          <span className="font-mono">{point.eventCount}</span>
        </div>
      )}
    </div>
  );
}

function getSourceBadgeClass(sourceType: BalanceForecastSourceType): string {
  switch (sourceType) {
    case 'RECURRING_INCOME':
      return 'bg-green-500/10 text-green-500';
    case 'RECURRING_EXPENSE':
      return 'bg-red-500/10 text-red-500';
    case 'RECURRING_TRANSFER_IN':
      return 'bg-blue-500/10 text-blue-500';
    case 'RECURRING_TRANSFER_OUT':
      return 'bg-slate-500/10 text-slate-400';
    case 'CREDIT_CARD_STATEMENT':
      return 'bg-amber-500/10 text-amber-500';
  }
}

function SourceIcon({ sourceType }: { sourceType: BalanceForecastSourceType }) {
  switch (sourceType) {
    case 'RECURRING_INCOME':
      return <ArrowDownLeft className="size-3.5" />;
    case 'RECURRING_EXPENSE':
      return <ArrowUpRight className="size-3.5" />;
    case 'RECURRING_TRANSFER_IN':
    case 'RECURRING_TRANSFER_OUT':
      return <ArrowLeftRight className="size-3.5" />;
    case 'CREDIT_CARD_STATEMENT':
      return <CreditCard className="size-3.5" />;
  }
}

export default function BalanceForecastPage() {
  const { t } = useTranslation('forecast');
  useDocumentTitle(t('title'));

  const [days, setDays] = useState<ForecastHorizonDays>(90);
  const [selectedAccountId, setSelectedAccountId] = useState<number | undefined>(undefined);
  const [includeCreditCards, setIncludeCreditCards] = useState<boolean>(true);
  const [eventFilter, setEventFilter] = useState<EventFilter>('ALL');

  const { isAmountsVisible } = useVisibility();
  const { format: formatCurrency, formatCompact } = useFormatCurrency();
  const { date: formatDate } = useDateFormatter();

  const { data: accounts } = useAccounts('active');
  const cashAccounts = useMemo(
    () => (accounts ?? []).filter(account => CASH_ACCOUNT_TYPES.has(account.type)),
    [accounts]
  );

  const {
    data: forecast,
    isLoading,
    error,
    refetch,
  } = useBalanceForecast({
    days,
    accountId: selectedAccountId,
    includeCreditCards,
  });

  const currency = forecast?.currency || 'USD';
  const strokeColor = forecast?.hasNegativeBalance ? '#ef4444' : '#f59e0b';

  const maskAmount = (amount: number) =>
    isAmountsVisible ? formatCurrency(amount, currency) : '••••••';

  const filteredEvents = useMemo(() => {
    const events = forecast?.events ?? [];
    if (eventFilter === 'ALL') {
      return events;
    }
    if (eventFilter === 'INCOME') {
      return events.filter(
        event =>
          event.sourceType === 'RECURRING_INCOME' || event.sourceType === 'RECURRING_TRANSFER_IN'
      );
    }
    if (eventFilter === 'EXPENSE') {
      return events.filter(
        event =>
          event.sourceType === 'RECURRING_EXPENSE' || event.sourceType === 'RECURRING_TRANSFER_OUT'
      );
    }
    return events.filter(event => event.sourceType === 'CREDIT_CARD_STATEMENT');
  }, [forecast?.events, eventFilter]);

  const totalOutflowsCombined = forecast
    ? forecast.totalOutflows + forecast.totalCreditCardOutflows
    : 0;

  return (
    <div className="space-y-6 xl:p-8">
      <PageHeader title={t('title')} description={t('subtitle')} />

      {/* Filters bar */}
      <div className="bg-surface border border-border rounded-xl p-4 flex flex-wrap items-center gap-4">
        <div className="flex items-center gap-2">
          <span className="text-xs font-medium text-text-secondary uppercase tracking-wide">
            {t('filters.horizon')}
          </span>
          <div className="inline-flex rounded-lg border border-border bg-background p-0.5">
            {HORIZON_OPTIONS.map(option => (
              <button
                key={option}
                type="button"
                onClick={() => setDays(option)}
                className={cn(
                  'px-3 py-1 text-xs font-medium rounded-md transition-colors',
                  days === option
                    ? 'bg-primary text-primary-foreground'
                    : 'text-text-secondary hover:text-text-primary'
                )}
              >
                {t(`filters.horizons.${option}`)}
              </button>
            ))}
          </div>
        </div>

        <div className="flex items-center gap-2">
          <label
            htmlFor="forecast-account-filter"
            className="text-xs font-medium text-text-secondary uppercase tracking-wide"
          >
            {t('filters.account')}
          </label>
          <select
            id="forecast-account-filter"
            aria-label={t('filters.account')}
            value={selectedAccountId ?? ''}
            onChange={e =>
              setSelectedAccountId(e.target.value ? Number(e.target.value) : undefined)
            }
            className="rounded-lg border border-border bg-background px-3 py-1.5 text-sm text-text-primary focus:outline-none focus:ring-2 focus:ring-primary/50"
          >
            <option value="">{t('filters.allCashAccounts')}</option>
            {cashAccounts.map(account => (
              <option key={account.id} value={account.id}>
                {account.name}
              </option>
            ))}
          </select>
        </div>

        <label className="inline-flex items-center gap-2 text-sm text-text-primary cursor-pointer ml-auto">
          <input
            type="checkbox"
            checked={includeCreditCards}
            disabled={selectedAccountId !== undefined}
            onChange={e => setIncludeCreditCards(e.target.checked)}
            className="rounded border-border text-primary focus:ring-primary disabled:opacity-50"
          />
          <span className={cn(selectedAccountId !== undefined && 'text-text-secondary')}>
            {t('filters.includeCreditCards')}
          </span>
        </label>
      </div>

      {selectedAccountId !== undefined && (
        <div className="flex items-start gap-2 rounded-lg border border-blue-500/20 bg-blue-500/10 px-4 py-3 text-sm text-blue-400">
          <Info className="size-4 shrink-0 mt-0.5" />
          <span>{t('filters.creditCardSingleAccountNotice')}</span>
        </div>
      )}

      {isLoading ? (
        <div className="bg-surface border border-border rounded-xl p-12 text-center text-text-secondary">
          {t('loading')}
        </div>
      ) : error ? (
        <div className="bg-surface border border-red-500/30 rounded-xl p-8 text-center space-y-3">
          <p className="text-red-500 font-medium">{t('error.title')}</p>
          <Button variant="outline" size="sm" onClick={() => void refetch()}>
            <RefreshCw className="size-4 mr-2" />
            {t('error.retry')}
          </Button>
        </div>
      ) : forecast ? (
        <>
          {forecast.hasNegativeBalance && (
            <div
              role="alert"
              className="flex items-start gap-3 rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-3 text-red-500"
            >
              <AlertTriangle className="size-5 shrink-0 mt-0.5" />
              <div className="text-sm">
                <p className="font-semibold">{t('alert.negativeBalanceTitle')}</p>
                <p className="text-red-400">
                  {t('alert.negativeBalanceDescription', {
                    amount: maskAmount(forecast.lowestBalance),
                    date: formatDate(forecast.lowestBalanceDate),
                  })}
                </p>
              </div>
            </div>
          )}

          {/* KPI cards */}
          <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
            <div className="bg-surface border border-border rounded-xl p-4">
              <p className="text-xs font-medium text-text-secondary uppercase tracking-wide">
                {t('kpi.currentBalance')}
              </p>
              <p className="mt-2 text-2xl font-bold font-mono text-text-primary">
                {maskAmount(forecast.startingBalance)}
              </p>
              <p className="mt-1 text-xs text-text-secondary">
                {t('kpi.today')} ({formatDate(forecast.startDate)})
              </p>
            </div>

            <div className="bg-surface border border-border rounded-xl p-4">
              <p className="text-xs font-medium text-text-secondary uppercase tracking-wide">
                {t('kpi.projectedBalance')}
              </p>
              <p
                className={cn(
                  'mt-2 text-2xl font-bold font-mono',
                  forecast.endingBalance < 0 ? 'text-red-500' : 'text-text-primary'
                )}
              >
                {maskAmount(forecast.endingBalance)}
              </p>
              <p
                className={cn(
                  'mt-1 text-xs font-medium',
                  forecast.netChange >= 0 ? 'text-green-500' : 'text-red-500'
                )}
              >
                {forecast.netChange >= 0 ? '+' : ''}
                {maskAmount(forecast.netChange)} ({forecast.netChange >= 0 ? '+' : ''}
                {formatPercentage(forecast.netChangePercentage)})
              </p>
            </div>

            <div
              className={cn(
                'bg-surface border rounded-xl p-4',
                forecast.hasNegativeBalance ? 'border-red-500/40' : 'border-border'
              )}
            >
              <p className="text-xs font-medium text-text-secondary uppercase tracking-wide">
                {t('kpi.lowestBalance')}
              </p>
              <p
                className={cn(
                  'mt-2 text-2xl font-bold font-mono',
                  forecast.hasNegativeBalance ? 'text-red-500' : 'text-text-primary'
                )}
              >
                {maskAmount(forecast.lowestBalance)}
              </p>
              <p className="mt-1 text-xs text-text-secondary">
                {t('kpi.lowestOnDate', { date: formatDate(forecast.lowestBalanceDate) })}
              </p>
            </div>

            <div className="bg-surface border border-border rounded-xl p-4">
              <p className="text-xs font-medium text-text-secondary uppercase tracking-wide">
                {t('kpi.inflowsOutflows')}
              </p>
              <div className="mt-2 space-y-1 text-sm">
                <div className="flex items-center justify-between">
                  <span className="text-text-secondary">{t('kpi.inflows')}</span>
                  <span className="font-mono font-semibold text-green-500">
                    +{maskAmount(forecast.totalInflows)}
                  </span>
                </div>
                <div className="flex items-center justify-between">
                  <span className="text-text-secondary">{t('kpi.outflows')}</span>
                  <span className="font-mono font-semibold text-red-500">
                    -{maskAmount(totalOutflowsCombined)}
                  </span>
                </div>
                {forecast.creditCardsApplied && forecast.totalCreditCardOutflows > 0 && (
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-text-secondary">{t('kpi.creditCards')}</span>
                    <span className="font-mono text-amber-500">
                      -{maskAmount(forecast.totalCreditCardOutflows)}
                    </span>
                  </div>
                )}
              </div>
            </div>
          </div>

          {/* Chart */}
          <div className="bg-surface border border-border rounded-xl p-5">
            <div className="flex items-center gap-2 mb-4">
              <LineChartIcon className="size-4 text-primary" />
              <h2 className="text-base font-semibold text-text-primary">{t('chart.title')}</h2>
            </div>
            <div className="h-[320px] w-full">
              <ResponsiveContainer width="100%" height="100%">
                <AreaChart
                  data={forecast.points}
                  margin={{ top: 10, right: 16, left: 8, bottom: 0 }}
                >
                  <defs>
                    <linearGradient id="balanceForecastPageGrad" x1="0" y1="0" x2="0" y2="1">
                      <stop offset="5%" stopColor={strokeColor} stopOpacity={0.28} />
                      <stop offset="95%" stopColor={strokeColor} stopOpacity={0.0} />
                    </linearGradient>
                  </defs>
                  <CartesianGrid strokeDasharray="3 3" stroke="rgba(148,163,184,0.18)" />
                  <XAxis
                    dataKey="date"
                    tickFormatter={value => formatDate(String(value))}
                    tick={{ fontSize: 12, fill: 'var(--color-text-secondary, #94a3b8)' }}
                    minTickGap={32}
                  />
                  <YAxis
                    tickFormatter={val =>
                      isAmountsVisible ? formatCompact(Number(val), currency) : '•••'
                    }
                    tick={{ fontSize: 12, fill: 'var(--color-text-secondary, #94a3b8)' }}
                    width={76}
                  />
                  <ReferenceLine y={0} stroke="#ef4444" strokeDasharray="4 4" />
                  <Tooltip
                    content={
                      <ForecastChartTooltip
                        currency={currency}
                        isAmountsVisible={isAmountsVisible}
                        formatCurrency={formatCurrency}
                        formatDate={formatDate}
                        labels={{
                          balance: t('chart.balance'),
                          inflows: t('chart.inflows'),
                          outflows: t('chart.outflows'),
                          creditCards: t('chart.creditCards'),
                          events: t('chart.events'),
                        }}
                      />
                    }
                  />
                  <Area
                    type="monotone"
                    dataKey="balance"
                    stroke={strokeColor}
                    strokeWidth={2.5}
                    fill="url(#balanceForecastPageGrad)"
                    isAnimationActive={false}
                  />
                </AreaChart>
              </ResponsiveContainer>
            </div>
          </div>

          {/* Upcoming events */}
          <div className="bg-surface border border-border rounded-xl p-5">
            <div className="flex flex-wrap items-center justify-between gap-3 mb-4">
              <div>
                <h2 className="text-base font-semibold text-text-primary">{t('events.title')}</h2>
                <p className="text-xs text-text-secondary">
                  {t('events.count', { count: forecast.events.length })}
                </p>
              </div>
              <div className="inline-flex flex-wrap rounded-lg border border-border bg-background p-0.5 gap-0.5">
                {(['ALL', 'INCOME', 'EXPENSE', 'CREDIT_CARD'] as EventFilter[]).map(filterKey => {
                  const translationKey =
                    filterKey === 'ALL'
                      ? 'all'
                      : filterKey === 'INCOME'
                        ? 'income'
                        : filterKey === 'EXPENSE'
                          ? 'expense'
                          : 'creditCards';
                  return (
                    <button
                      key={filterKey}
                      type="button"
                      onClick={() => setEventFilter(filterKey)}
                      className={cn(
                        'px-2.5 py-1 text-xs font-medium rounded-md transition-colors',
                        eventFilter === filterKey
                          ? 'bg-primary text-primary-foreground'
                          : 'text-text-secondary hover:text-text-primary'
                      )}
                    >
                      {t(`events.filters.${translationKey}`)}
                    </button>
                  );
                })}
              </div>
            </div>

            {forecast.events.length === 0 ? (
              <div className="py-10 text-center space-y-3">
                <p className="font-medium text-text-primary">{t('empty.title')}</p>
                <p className="text-sm text-text-secondary max-w-lg mx-auto">
                  {t('empty.description')}
                </p>
                <div className="flex flex-wrap items-center justify-center gap-3 pt-2">
                  <Link
                    to={ROUTES.RECURRING_TRANSACTIONS}
                    className="inline-flex items-center px-3 py-1.5 rounded-lg bg-primary text-primary-foreground text-sm font-medium hover:opacity-90"
                  >
                    {t('empty.manageRecurring')}
                  </Link>
                  <Link
                    to={ROUTES.CREDIT_CARDS}
                    className="inline-flex items-center px-3 py-1.5 rounded-lg border border-border text-text-primary text-sm font-medium hover:bg-surface-elevated"
                  >
                    {t('empty.viewCreditCards')}
                  </Link>
                </div>
              </div>
            ) : filteredEvents.length === 0 ? (
              <p className="py-6 text-center text-sm text-text-secondary">
                {t('events.emptyFiltered')}
              </p>
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead>
                    <tr className="border-b border-border text-left text-xs uppercase tracking-wide text-text-secondary">
                      <th className="py-2.5 pr-4">{t('events.columns.date')}</th>
                      <th className="py-2.5 pr-4">{t('events.columns.description')}</th>
                      <th className="py-2.5 pr-4">{t('events.columns.account')}</th>
                      <th className="py-2.5 pr-4">{t('events.columns.source')}</th>
                      <th className="py-2.5 pr-4 text-right">{t('events.columns.amount')}</th>
                      <th className="py-2.5 text-right">{t('events.columns.balanceAfter')}</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-border/60">
                    {filteredEvents.map((event, idx) => (
                      <tr
                        key={`${event.sourceType}-${event.accountId}-${event.date}-${idx}`}
                        className="hover:bg-surface-elevated/50"
                      >
                        <td className="py-2.5 pr-4 whitespace-nowrap text-text-secondary">
                          {formatDate(event.date)}
                        </td>
                        <td className="py-2.5 pr-4 font-medium text-text-primary">{event.title}</td>
                        <td className="py-2.5 pr-4 text-text-secondary whitespace-nowrap">
                          {event.accountName}
                        </td>
                        <td className="py-2.5 pr-4 whitespace-nowrap">
                          <span
                            className={cn(
                              'inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium',
                              getSourceBadgeClass(event.sourceType)
                            )}
                          >
                            <SourceIcon sourceType={event.sourceType} />
                            {t(`events.sources.${event.sourceType}`)}
                          </span>
                        </td>
                        <td
                          className={cn(
                            'py-2.5 pr-4 text-right font-mono font-semibold whitespace-nowrap',
                            event.amountInBaseCurrency >= 0 ? 'text-green-500' : 'text-red-500'
                          )}
                        >
                          {event.amountInBaseCurrency >= 0 ? '+' : ''}
                          {maskAmount(event.amountInBaseCurrency)}
                        </td>
                        <td
                          className={cn(
                            'py-2.5 text-right font-mono whitespace-nowrap',
                            event.balanceAfter < 0 ? 'text-red-500' : 'text-text-primary'
                          )}
                        >
                          {maskAmount(event.balanceAfter)}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        </>
      ) : null}
    </div>
  );
}
