import { useState, useEffect } from 'react';
import { useTranslation } from 'react-i18next';
import { X, Link2, ArrowRightLeft } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { CurrencyAmount } from '@/components/ui/CurrencyAmount';
import { useAccounts } from '@/hooks/useAccounts';
import {
  useCandidateStatementPayments,
  useLinkStatementPayment,
  usePayStatement,
} from '@/hooks/useCreditCards';
import { useToday } from '@/hooks/useReportingCalendar';
import type { CreditCardStatementSummary } from '@/types/creditCard';
import { apiErrorMessage } from '@/utils/api-error';

interface PayStatementDialogProps {
  isOpen: boolean;
  onClose: () => void;
  statement: CreditCardStatementSummary;
  currency: string;
}

export function PayStatementDialog({
  isOpen,
  onClose,
  statement,
  currency,
}: PayStatementDialogProps) {
  const { t } = useTranslation('creditCards');
  const today = useToday();
  const [tab, setTab] = useState<'new' | 'link'>('new');
  const [sourceAccountId, setSourceAccountId] = useState<string>('');
  const [amount, setAmount] = useState<string>(
    statement.remainingAmount > 0 ? statement.remainingAmount.toFixed(2) : ''
  );
  const [paymentDate, setPaymentDate] = useState<string>(today);
  const [notes, setNotes] = useState<string>('');
  const [selectedCandidateId, setSelectedCandidateId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);

  const { data: accountsData } = useAccounts('active');
  const sourceAccounts = (accountsData ?? []).filter(
    acc => acc.id !== statement.accountId && acc.type !== 'CREDIT_CARD'
  );

  const { data: candidates = [], isLoading: loadingCandidates } = useCandidateStatementPayments(
    statement.id,
    isOpen && tab === 'link' && statement.id !== null
  );

  const payMutation = usePayStatement();
  const linkMutation = useLinkStatementPayment();

  useEffect(() => {
    if (isOpen) {
      setAmount(statement.remainingAmount > 0 ? statement.remainingAmount.toFixed(2) : '');
      setPaymentDate(today);
      setNotes('');
      setError(null);
      setSelectedCandidateId(null);
    }
  }, [isOpen, statement.remainingAmount, today]);

  if (!isOpen || statement.id === null) {
    return null;
  }

  const handlePaySubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    const parsedAmount = Number(amount);
    if (!sourceAccountId || !Number.isFinite(parsedAmount) || parsedAmount <= 0) {
      setError(t('payments.selectSourceAccount'));
      return;
    }
    try {
      await payMutation.mutateAsync({
        statementId: statement.id!,
        request: {
          sourceAccountId: Number(sourceAccountId),
          amount: parsedAmount,
          paymentDate,
          notes: notes.trim() || undefined,
        },
      });
      onClose();
    } catch (err) {
      setError(apiErrorMessage(err, 'Failed to process payment'));
    }
  };

  const handleLinkSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (selectedCandidateId === null) return;
    const candidate = candidates.find(c => c.id === selectedCandidateId);
    const amountApplied = candidate ? Math.abs(candidate.amount) : Number(amount);
    try {
      await linkMutation.mutateAsync({
        statementId: statement.id!,
        request: {
          transactionId: selectedCandidateId,
          amountApplied,
        },
      });
      onClose();
    } catch (err) {
      setError(apiErrorMessage(err, 'Failed to process payment'));
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
      role="dialog"
      aria-modal="true"
      aria-label={t('payments.dialogTitle', { month: statement.referenceMonth })}
    >
      <div className="w-full max-w-lg rounded-xl border border-border bg-surface p-6 shadow-xl">
        <div className="flex items-center justify-between border-b border-border pb-3 mb-4">
          <h2 className="text-lg font-semibold text-text-primary">
            {t('payments.dialogTitle', { month: statement.referenceMonth })}
          </h2>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1 text-text-muted hover:bg-surface-elevated hover:text-text-primary"
            aria-label={t('payments.cancel')}
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="mb-4 flex gap-2 rounded-lg bg-surface-elevated p-1">
          <button
            type="button"
            onClick={() => setTab('new')}
            className={`flex flex-1 items-center justify-center gap-1.5 rounded-md px-3 py-1.5 text-sm font-medium transition ${
              tab === 'new'
                ? 'bg-surface text-text-primary shadow-sm'
                : 'text-text-secondary hover:text-text-primary'
            }`}
          >
            <ArrowRightLeft className="h-4 w-4" />
            {t('payments.tabNew')}
          </button>
          <button
            type="button"
            onClick={() => setTab('link')}
            className={`flex flex-1 items-center justify-center gap-1.5 rounded-md px-3 py-1.5 text-sm font-medium transition ${
              tab === 'link'
                ? 'bg-surface text-text-primary shadow-sm'
                : 'text-text-secondary hover:text-text-primary'
            }`}
          >
            <Link2 className="h-4 w-4" />
            {t('payments.tabLink')}
          </button>
        </div>

        {error && (
          <div role="alert" className="mb-4 rounded-lg border border-error/40 bg-error/10 p-3 text-sm text-error">
            {error}
          </div>
        )}

        {tab === 'new' ? (
          <form onSubmit={handlePaySubmit} className="space-y-4">
            <div>
              <label
                htmlFor="cc-pay-source"
                className="mb-1 block text-sm font-medium text-text-secondary"
              >
                {t('payments.sourceAccount')}
              </label>
              <select
                id="cc-pay-source"
                value={sourceAccountId}
                onChange={e => setSourceAccountId(e.target.value)}
                required
                className="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-text-primary"
              >
                <option value="">{t('payments.selectSourceAccount')}</option>
                {sourceAccounts.map(acc => (
                  <option key={acc.id} value={acc.id}>
                    {acc.name} ({acc.currency})
                  </option>
                ))}
              </select>
            </div>

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div>
                <Input
                  label={t('payments.amount')}
                  type="number"
                  step="0.01"
                  min="0.01"
                  required
                  value={amount}
                  onChange={e => setAmount(e.target.value)}
                />
                {statement.remainingAmount > 0 && (
                  <button
                    type="button"
                    onClick={() => setAmount(statement.remainingAmount.toFixed(2))}
                    className="mt-1 text-xs text-primary hover:underline"
                  >
                    {t('payments.fullAmount')}:{' '}
                    <CurrencyAmount amount={statement.remainingAmount} currency={currency} inline />
                  </button>
                )}
              </div>
              <Input
                label={t('payments.paymentDate')}
                type="date"
                required
                value={paymentDate}
                onChange={e => setPaymentDate(e.target.value)}
              />
            </div>

            <Input
              label={t('payments.notes')}
              type="text"
              value={notes}
              onChange={e => setNotes(e.target.value)}
            />

            <div className="flex justify-end gap-2 pt-2">
              <Button type="button" variant="outline" onClick={onClose}>
                {t('payments.cancel')}
              </Button>
              <Button type="submit" disabled={payMutation.isPending}>
                {t('payments.confirmPay')}
              </Button>
            </div>
          </form>
        ) : (
          <form onSubmit={handleLinkSubmit} className="space-y-4">
            {loadingCandidates ? (
              <p className="py-6 text-center text-sm text-text-muted">Loading...</p>
            ) : candidates.length === 0 ? (
              <p className="rounded-lg border border-dashed border-border p-4 text-center text-sm text-text-muted">
                {t('payments.noCandidates')}
              </p>
            ) : (
              <div className="max-h-60 space-y-2 overflow-y-auto">
                {candidates.map(tx => (
                  <label
                    key={tx.id}
                    className={`flex cursor-pointer items-center justify-between rounded-lg border p-3 transition ${
                      selectedCandidateId === tx.id
                        ? 'border-primary bg-primary/5'
                        : 'border-border hover:bg-surface-elevated/50'
                    }`}
                  >
                    <div className="flex items-center gap-2 min-w-0">
                      <input
                        type="radio"
                        name="candidatePayment"
                        checked={selectedCandidateId === tx.id}
                        onChange={() => setSelectedCandidateId(tx.id)}
                      />
                      <div className="min-w-0">
                        <p className="truncate text-sm font-medium text-text-primary">
                          {tx.payee || tx.description}
                        </p>
                        <p className="text-xs text-text-muted">{tx.date}</p>
                      </div>
                    </div>
                    <span className="font-mono text-sm font-semibold text-success">
                      <CurrencyAmount amount={tx.amount} currency={currency} inline />
                    </span>
                  </label>
                ))}
              </div>
            )}

            <div className="flex justify-end gap-2 pt-2">
              <Button type="button" variant="outline" onClick={onClose}>
                {t('payments.cancel')}
              </Button>
              <Button
                type="submit"
                disabled={selectedCandidateId === null || linkMutation.isPending}
              >
                {t('payments.confirmLink')}
              </Button>
            </div>
          </form>
        )}
      </div>
    </div>
  );
}
