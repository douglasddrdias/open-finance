import { useState, useEffect, useMemo } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useTranslation } from 'react-i18next';
import {
  CreditCard,
  ChevronLeft,
  ChevronRight,
  Calendar,
  CheckCircle2,
  Lock,
  Unlock,
  Upload,
  Trash2,
  Sparkles,
} from 'lucide-react';
import { Card } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { CurrencyAmount } from '@/components/ui/CurrencyAmount';
import { PayStatementDialog } from '@/components/credit-cards/PayStatementDialog';
import {
  useCloseStatement,
  useCreditCardCommitments,
  useCreditCardStatementDetail,
  useCreditCardStatements,
  useCreditCards,
  useEnsureCreditCardStatement,
  useReopenStatement,
  useUnlinkStatementPayment,
} from '@/hooks/useCreditCards';
import { ROUTES } from '@/constants/routes';
import type { CreditCardStatementStatus } from '@/types/creditCard';

const STATUS_BADGE_CLASSES: Record<CreditCardStatementStatus, string> = {
  OPEN: 'bg-primary/15 text-primary border-primary/30',
  CLOSED: 'bg-amber-500/15 text-amber-500 border-amber-500/30',
  PARTIALLY_PAID: 'bg-sky-500/15 text-sky-500 border-sky-500/30',
  PAID: 'bg-success/15 text-success border-success/30',
  OVERDUE: 'bg-error/15 text-error border-error/30',
};

function shiftMonth(ym: string, delta: number): string {
  const [y, m] = ym.split('-').map(Number);
  const date = new Date(Date.UTC(y, m - 1 + delta, 1));
  return `${date.getUTCFullYear()}-${String(date.getUTCMonth() + 1).padStart(2, '0')}`;
}

export default function CreditCardsPage() {
  const { t } = useTranslation('creditCards');
  const [searchParams, setSearchParams] = useSearchParams();
  const requestedAccountId = searchParams.get('accountId')
    ? Number(searchParams.get('accountId'))
    : null;

  const { data: cards = [], isLoading: loadingCards } = useCreditCards();
  const [selectedCardId, setSelectedCardId] = useState<number | null>(requestedAccountId);
  const [selectedMonth, setSelectedMonth] = useState<string | null>(null);
  const [payDialogOpen, setPayDialogOpen] = useState(false);

  useEffect(() => {
    if (cards.length === 0) return;
    if (requestedAccountId && cards.some(c => c.accountId === requestedAccountId)) {
      setSelectedCardId(requestedAccountId);
    } else if (!selectedCardId || !cards.some(c => c.accountId === selectedCardId)) {
      setSelectedCardId(cards[0].accountId);
    }
  }, [cards, requestedAccountId, selectedCardId]);

  const activeCard = useMemo(
    () => cards.find(c => c.accountId === selectedCardId) ?? cards[0] ?? null,
    [cards, selectedCardId]
  );

  useEffect(() => {
    if (activeCard && !selectedMonth) {
      setSelectedMonth(activeCard.currentStatement.referenceMonth);
    }
  }, [activeCard, selectedMonth]);

  const { data: statements = [] } = useCreditCardStatements(activeCard?.accountId ?? null, 6);
  const { data: detail, isLoading: loadingDetail } = useCreditCardStatementDetail(
    activeCard?.accountId ?? null,
    selectedMonth
  );
  const { data: commitments = [] } = useCreditCardCommitments(activeCard?.accountId ?? null, 12);

  const ensureStatement = useEnsureCreditCardStatement();
  const closeStatement = useCloseStatement();
  const reopenStatement = useReopenStatement();
  const unlinkPayment = useUnlinkStatementPayment();

  const summary = detail?.summary ?? activeCard?.currentStatement ?? null;

  const handleSelectCard = (accountId: number) => {
    setSelectedCardId(accountId);
    setSearchParams({ accountId: String(accountId) });
    const found = cards.find(c => c.accountId === accountId);
    setSelectedMonth(found?.currentStatement.referenceMonth ?? null);
  };

  const handleOpenPayDialog = async () => {
    if (!activeCard || !selectedMonth || !summary) return;
    if (summary.id === null) {
      await ensureStatement.mutateAsync({
        accountId: activeCard.accountId,
        referenceMonth: selectedMonth,
      });
    }
    setPayDialogOpen(true);
  };

  const handleCloseStatement = async () => {
    if (!activeCard || !selectedMonth || !summary) return;
    let statementId = summary.id;
    if (statementId === null) {
      const ensured = await ensureStatement.mutateAsync({
        accountId: activeCard.accountId,
        referenceMonth: selectedMonth,
      });
      statementId = ensured.summary.id;
    }
    if (statementId !== null) {
      await closeStatement.mutateAsync(statementId);
    }
  };

  const handleReopenStatement = async () => {
    if (!summary || summary.id === null) return;
    await reopenStatement.mutateAsync(summary.id);
  };

  const nonZeroCommitments = commitments.filter(c => c.totalAmount > 0);

  return (
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="text-2xl font-bold text-text-primary flex items-center gap-2">
              <CreditCard className="h-6 w-6 text-primary" />
              {t('title')}
            </h1>
            <p className="text-sm text-text-secondary mt-1">{t('subtitle')}</p>
          </div>
          <Link to={ROUTES.IMPORT}>
            <Button variant="outline" className="gap-2">
              <Upload className="h-4 w-4" />
              {t('importStatement')}
            </Button>
          </Link>
        </div>

        {loadingCards ? (
          <Card className="p-8 text-center text-text-muted">Loading...</Card>
        ) : cards.length === 0 ? (
          <Card className="p-10 text-center space-y-3">
            <CreditCard className="h-10 w-10 mx-auto text-text-muted" />
            <h2 className="text-lg font-semibold text-text-primary">{t('emptyTitle')}</h2>
            <p className="text-sm text-text-secondary max-w-md mx-auto">{t('emptyDescription')}</p>
            <div className="pt-2">
              <Link to={ROUTES.ACCOUNTS}>
                <Button>{t('createCard')}</Button>
              </Link>
            </div>
          </Card>
        ) : (
          activeCard && (
            <>
              {/* Card Selector */}
              {cards.length > 1 && (
                <div className="flex flex-wrap gap-2">
                  {cards.map(card => (
                    <button
                      key={card.accountId}
                      type="button"
                      onClick={() => handleSelectCard(card.accountId)}
                      className={`rounded-lg border px-4 py-2 text-sm font-medium transition ${
                        card.accountId === activeCard.accountId
                          ? 'border-primary bg-primary/10 text-primary'
                          : 'border-border bg-surface text-text-secondary hover:text-text-primary'
                      }`}
                    >
                      {card.accountName}
                      {card.accountNumber ? ` ••••${card.accountNumber.slice(-4)}` : ''}
                    </button>
                  ))}
                </div>
              )}

              {/* KPI Row: Limit & Cycle Dates */}
              <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
                <Card className="p-5 space-y-3 lg:col-span-2">
                  <div className="flex items-center justify-between">
                    <div>
                      <p className="text-xs uppercase tracking-wider text-text-muted">
                        {t('limit.title')}
                      </p>
                      <h2 className="text-lg font-semibold text-text-primary">
                        {activeCard.accountName}
                        {activeCard.institutionName ? ` · ${activeCard.institutionName}` : ''}
                      </h2>
                    </div>
                    {activeCard.creditLimit !== null ? (
                      <div className="text-right">
                        <p className="text-xs text-text-muted">{t('limit.available')}</p>
                        <p className="text-xl font-bold font-mono text-success">
                          <CurrencyAmount
                            amount={activeCard.availableLimit ?? 0}
                            currency={activeCard.currency}
                            inline
                          />
                        </p>
                      </div>
                    ) : (
                      <span className="text-xs text-text-muted">{t('limit.notConfigured')}</span>
                    )}
                  </div>

                  {activeCard.creditLimit !== null && activeCard.creditLimit > 0 ? (
                    <>
                      <div className="h-2.5 w-full rounded-full bg-surface-elevated overflow-hidden">
                        <div
                          className="h-full rounded-full bg-primary transition-all"
                          style={{ width: `${activeCard.utilizationPercent ?? 0}%` }}
                        />
                      </div>
                      <div className="grid grid-cols-3 gap-3 pt-1 text-xs">
                        <div>
                          <p className="text-text-muted">{t('limit.currentDebt')}</p>
                          <p className="font-mono font-semibold text-text-primary">
                            <CurrencyAmount
                              amount={activeCard.currentDebt}
                              currency={activeCard.currency}
                              inline
                            />
                          </p>
                        </div>
                        <div>
                          <p className="text-text-muted">{t('limit.futureInstallments')}</p>
                          <p className="font-mono font-semibold text-amber-500">
                            <CurrencyAmount
                              amount={activeCard.committedFutureInstallments}
                              currency={activeCard.currency}
                              inline
                            />
                          </p>
                        </div>
                        <div className="text-right">
                          <p className="text-text-muted">{t('limit.title')}</p>
                          <p className="font-mono font-semibold text-text-primary">
                            <CurrencyAmount
                              amount={activeCard.creditLimit}
                              currency={activeCard.currency}
                              inline
                            />
                          </p>
                        </div>
                      </div>
                    </>
                  ) : (
                    <p className="text-xs text-text-muted">{t('limit.configureHint')}</p>
                  )}
                </Card>

                <Card className="p-5 flex flex-col justify-between space-y-3">
                  <div className="space-y-2 text-sm">
                    <div className="flex items-center justify-between">
                      <span className="text-text-secondary flex items-center gap-1.5">
                        <Calendar className="h-4 w-4 text-primary" />
                        {t('cycle.bestPurchaseDate')}
                      </span>
                      <span className="font-mono font-semibold text-text-primary">
                        {activeCard.bestPurchaseDate ?? '—'}
                      </span>
                    </div>
                    {summary && (
                      <>
                        <div className="flex items-center justify-between">
                          <span className="text-text-secondary">{t('cycle.closingDate')}</span>
                          <span className="font-mono text-text-primary">{summary.closingDate}</span>
                        </div>
                        <div className="flex items-center justify-between">
                          <span className="text-text-secondary">{t('cycle.dueDate')}</span>
                          <span className="font-mono font-semibold text-text-primary">
                            {summary.dueDate}
                          </span>
                        </div>
                      </>
                    )}
                  </div>
                </Card>
              </div>

              {/* Cycle Navigator & Statement Header */}
              {selectedMonth && summary && (
                <Card className="p-5 space-y-5">
                  <div className="flex flex-wrap items-center justify-between gap-4 border-b border-border pb-4">
                    <div className="flex items-center gap-2">
                      <Button
                        variant="outline"
                        size="sm"
                        aria-label={t('cycle.previous')}
                        onClick={() => setSelectedMonth(shiftMonth(selectedMonth, -1))}
                      >
                        <ChevronLeft className="h-4 w-4" />
                      </Button>
                      <div className="px-2 text-center">
                        <div className="flex items-center justify-center gap-2">
                          <span className="text-lg font-bold font-mono text-text-primary">
                            {selectedMonth}
                          </span>
                          <span
                            className={`rounded-full border px-2.5 py-0.5 text-xs font-medium ${STATUS_BADGE_CLASSES[summary.status]}`}
                          >
                            {t(`status.${summary.status}`)}
                          </span>
                          {summary.futureCycle && (
                            <span className="rounded-full bg-amber-500/15 px-2 py-0.5 text-xs font-medium text-amber-500">
                              {t('cycle.futureBadge')}
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-text-muted">
                          {t('cycle.period')}: {summary.periodStart} — {summary.periodEnd}
                        </p>
                      </div>
                      <Button
                        variant="outline"
                        size="sm"
                        aria-label={t('cycle.next')}
                        onClick={() => setSelectedMonth(shiftMonth(selectedMonth, 1))}
                      >
                        <ChevronRight className="h-4 w-4" />
                      </Button>
                    </div>

                    <div className="flex flex-wrap items-center gap-2">
                      {!summary.futureCycle && summary.status === 'OPEN' && (
                        <Button
                          variant="outline"
                          size="sm"
                          className="gap-1.5"
                          onClick={handleCloseStatement}
                          disabled={closeStatement.isPending || ensureStatement.isPending}
                        >
                          <Lock className="h-4 w-4" />
                          {t('actions.closeStatement')}
                        </Button>
                      )}
                      {summary.id !== null && summary.status !== 'OPEN' && (
                        <Button
                          variant="outline"
                          size="sm"
                          className="gap-1.5"
                          onClick={handleReopenStatement}
                          disabled={reopenStatement.isPending}
                        >
                          <Unlock className="h-4 w-4" />
                          {t('actions.reopenStatement')}
                        </Button>
                      )}
                      {!summary.futureCycle && summary.remainingAmount > 0 && (
                        <Button
                          size="sm"
                          className="gap-1.5"
                          onClick={handleOpenPayDialog}
                          disabled={ensureStatement.isPending}
                        >
                          <CheckCircle2 className="h-4 w-4" />
                          {t('actions.payStatement')}
                        </Button>
                      )}
                    </div>
                  </div>

                  {/* Quick month pills */}
                  {statements.length > 0 && (
                    <div className="flex flex-wrap gap-1.5">
                      {statements.slice(0, 8).map(st => (
                        <button
                          key={st.referenceMonth}
                          type="button"
                          onClick={() => setSelectedMonth(st.referenceMonth)}
                          className={`rounded-md border px-2.5 py-1 text-xs font-mono transition ${
                            st.referenceMonth === selectedMonth
                              ? 'border-primary bg-primary/10 text-primary font-semibold'
                              : 'border-border text-text-secondary hover:text-text-primary'
                          }`}
                        >
                          {st.referenceMonth}
                        </button>
                      ))}
                    </div>
                  )}

                  {/* Statement totals */}
                  <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                    <div className="rounded-lg bg-surface-elevated/60 p-3">
                      <p className="text-xs text-text-muted">{t('cycle.total')}</p>
                      <p className="text-lg font-bold font-mono text-text-primary">
                        <CurrencyAmount
                          amount={
                            summary.futureCycle ? summary.projectedTotal : summary.statementTotal
                          }
                          currency={activeCard.currency}
                          inline
                        />
                      </p>
                    </div>
                    <div className="rounded-lg bg-surface-elevated/60 p-3">
                      <p className="text-xs text-text-muted">{t('cycle.paid')}</p>
                      <p className="text-lg font-bold font-mono text-success">
                        <CurrencyAmount
                          amount={summary.paidAmount}
                          currency={activeCard.currency}
                          inline
                        />
                      </p>
                    </div>
                    <div className="rounded-lg bg-surface-elevated/60 p-3">
                      <p className="text-xs text-text-muted">{t('cycle.remaining')}</p>
                      <p className="text-lg font-bold font-mono text-error">
                        <CurrencyAmount
                          amount={summary.remainingAmount}
                          currency={activeCard.currency}
                          inline
                        />
                      </p>
                    </div>
                    <div className="rounded-lg bg-surface-elevated/60 p-3">
                      <p className="text-xs text-text-muted">{t('cycle.projectedTotal')}</p>
                      <p className="text-lg font-bold font-mono text-amber-500">
                        <CurrencyAmount
                          amount={summary.projectedTotal}
                          currency={activeCard.currency}
                          inline
                        />
                      </p>
                    </div>
                  </div>

                  {/* Statement Entries (Real + Virtual Projected Installments) */}
                  <div className="space-y-2">
                    <h3 className="text-sm font-semibold text-text-primary">
                      {t('transactions.title')}
                    </h3>
                    {loadingDetail ? (
                      <p className="py-4 text-center text-sm text-text-muted">Loading...</p>
                    ) : (detail?.transactions.length ?? 0) === 0 &&
                      (detail?.projectedInstallments.length ?? 0) === 0 ? (
                      <p className="rounded-lg border border-dashed border-border p-6 text-center text-sm text-text-muted">
                        {t('transactions.empty')}
                      </p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full text-sm">
                          <thead>
                            <tr className="border-b border-border text-left text-xs text-text-muted">
                              <th className="py-2 pr-3">{t('transactions.date')}</th>
                              <th className="py-2 pr-3">{t('transactions.description')}</th>
                              <th className="py-2 pr-3">{t('transactions.category')}</th>
                              <th className="py-2 pr-3">{t('transactions.installment')}</th>
                              <th className="py-2 text-right">{t('transactions.amount')}</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-border/60">
                            {(detail?.transactions ?? []).map(tx => (
                              <tr key={`tx-${tx.id}`} className="hover:bg-surface-elevated/40">
                                <td className="py-2.5 pr-3 font-mono text-xs text-text-secondary">
                                  {tx.date}
                                </td>
                                <td className="py-2.5 pr-3 font-medium text-text-primary">
                                  {tx.payee || tx.description}
                                </td>
                                <td className="py-2.5 pr-3 text-xs text-text-secondary">
                                  {tx.categoryName || '—'}
                                </td>
                                <td className="py-2.5 pr-3 text-xs text-text-secondary">
                                  {tx.installmentNumber && tx.installmentTotal
                                    ? t('transactions.parcelLabel', {
                                        current: tx.installmentNumber,
                                        total: tx.installmentTotal,
                                      })
                                    : '—'}
                                </td>
                                <td
                                  className={`py-2.5 text-right font-mono font-semibold ${
                                    tx.type === 'INCOME' ? 'text-success' : 'text-text-primary'
                                  }`}
                                >
                                  {tx.type === 'INCOME' ? '-' : ''}
                                  <CurrencyAmount
                                    amount={tx.amount}
                                    currency={activeCard.currency}
                                    inline
                                  />
                                </td>
                              </tr>
                            ))}

                            {(detail?.projectedInstallments ?? []).map(proj => (
                              <tr
                                key={`proj-${proj.sourceTransactionId}-${proj.installmentNumber}`}
                                className="bg-amber-500/5"
                              >
                                <td className="py-2.5 pr-3 font-mono text-xs text-text-muted">
                                  {proj.originalPurchaseDate}
                                </td>
                                <td className="py-2.5 pr-3 font-medium text-text-primary flex items-center gap-2">
                                  <span>{proj.payee || proj.description}</span>
                                  <span className="inline-flex items-center gap-1 rounded-full bg-amber-500/15 px-2 py-0.5 text-[11px] font-medium text-amber-500">
                                    <Sparkles className="h-3 w-3" />
                                    {t('transactions.projectedBadge')}
                                  </span>
                                </td>
                                <td className="py-2.5 pr-3 text-xs text-text-secondary">
                                  {proj.categoryName || '—'}
                                </td>
                                <td className="py-2.5 pr-3 text-xs font-medium text-amber-500">
                                  {t('transactions.parcelLabel', {
                                    current: proj.installmentNumber,
                                    total: proj.installmentTotal,
                                  })}
                                </td>
                                <td className="py-2.5 text-right font-mono font-semibold text-amber-500">
                                  <CurrencyAmount
                                    amount={proj.amount}
                                    currency={activeCard.currency}
                                    inline
                                  />
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>

                  {/* Applied Payments */}
                  <div className="space-y-2 border-t border-border pt-4">
                    <h3 className="text-sm font-semibold text-text-primary">
                      {t('payments.title')}
                    </h3>
                    {(detail?.payments.length ?? 0) === 0 ? (
                      <p className="text-xs text-text-muted">{t('payments.empty')}</p>
                    ) : (
                      <div className="space-y-2">
                        {(detail?.payments ?? []).map(payment => (
                          <div
                            key={payment.id}
                            className="flex items-center justify-between rounded-lg border border-border px-3 py-2 text-sm"
                          >
                            <div>
                              <p className="font-medium text-text-primary">
                                {payment.sourceAccountName || payment.description || '—'}
                              </p>
                              <p className="text-xs text-text-muted">{payment.paymentDate}</p>
                            </div>
                            <div className="flex items-center gap-3">
                              <span className="font-mono font-semibold text-success">
                                <CurrencyAmount
                                  amount={payment.amountApplied}
                                  currency={activeCard.currency}
                                  inline
                                />
                              </span>
                              <button
                                type="button"
                                onClick={() =>
                                  unlinkPayment.mutate({
                                    statementId: payment.statementId,
                                    paymentId: payment.id,
                                  })
                                }
                                className="text-text-muted hover:text-error"
                                title={t('actions.unlinkPayment')}
                                aria-label={t('actions.unlinkPayment')}
                              >
                                <Trash2 className="h-4 w-4" />
                              </button>
                            </div>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                </Card>
              )}

              {/* Upcoming Installments Forecast */}
              <Card className="p-5 space-y-3">
                <h3 className="text-sm font-semibold text-text-primary">
                  {t('commitments.title')}
                </h3>
                {nonZeroCommitments.length === 0 ? (
                  <p className="text-xs text-text-muted">{t('commitments.empty')}</p>
                ) : (
                  <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 md:grid-cols-6">
                    {nonZeroCommitments.map(month => (
                      <button
                        key={month.referenceMonth}
                        type="button"
                        onClick={() => setSelectedMonth(month.referenceMonth)}
                        className="rounded-lg border border-border p-3 text-left transition hover:border-primary"
                      >
                        <p className="font-mono text-xs text-text-muted">{month.referenceMonth}</p>
                        <p className="font-mono text-sm font-bold text-text-primary mt-1">
                          <CurrencyAmount
                            amount={month.totalAmount}
                            currency={activeCard.currency}
                            inline
                          />
                        </p>
                        <p className="text-[11px] text-text-muted mt-0.5">
                          {t('commitments.installmentsCount', { count: month.installmentCount })}
                        </p>
                      </button>
                    ))}
                  </div>
                )}
              </Card>

              {summary && (
                <PayStatementDialog
                  isOpen={payDialogOpen}
                  onClose={() => setPayDialogOpen(false)}
                  statement={summary}
                  currency={activeCard.currency}
                />
              )}
            </>
          )
        )}
      </div>
  );
}
