import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { CheckCircle2 } from 'lucide-react';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/Dialog';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { CategorySelect } from '@/components/ui/CategorySelect';
import { useConfirmPendingCategory } from '@/hooks/useTransactions';
import type { CategoryRuleMatchMode, Transaction } from '@/types/transaction';

interface CategoryConfirmationDialogProps {
  transaction: Transaction | null;
  onClose: () => void;
}

export function CategoryConfirmationDialog({
  transaction,
  onClose,
}: CategoryConfirmationDialogProps) {
  const { t } = useTranslation('transactions');
  const confirmMutation = useConfirmPendingCategory();

  const defaultMatchText = transaction?.payee || transaction?.description || '';
  const [categoryId, setCategoryId] = useState<number | undefined>(transaction?.categoryId);
  const [createRule, setCreateRule] = useState(true);
  const [matchMode, setMatchMode] = useState<CategoryRuleMatchMode>('EXACT');
  const [matchText, setMatchText] = useState(defaultMatchText);
  const [applyToOtherPending, setApplyToOtherPending] = useState(true);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  useEffect(() => {
    if (!transaction) return;
    setCategoryId(transaction.categoryId);
    setCreateRule(Boolean(transaction.payee || transaction.description));
    setMatchMode('EXACT');
    setMatchText(transaction.payee || transaction.description || '');
    setApplyToOtherPending(true);
    setErrorMessage(null);
  }, [transaction]);

  if (!transaction) return null;

  const canCreateRule = createRule && categoryId != null && matchText.trim().length > 0;

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    setErrorMessage(null);

    if (createRule && !categoryId) {
      setErrorMessage(t('pendingConfirmation.selectCategoryForRule'));
      return;
    }
    if (createRule && !matchText.trim()) {
      setErrorMessage(t('pendingConfirmation.matchTextRequired'));
      return;
    }

    try {
      await confirmMutation.mutateAsync({
        transactionIds: [transaction.id],
        categoryId,
        createRule: canCreateRule
          ? {
              mode: matchMode,
              matchText: matchText.trim(),
              applyToOtherPending,
            }
          : undefined,
      });
      onClose();
    } catch {
      setErrorMessage(t('pendingConfirmation.error'));
    }
  };

  return (
    <Dialog open={!!transaction} onOpenChange={open => !open && onClose()}>
      <DialogContent className="sm:max-w-lg">
        <form onSubmit={handleSubmit} className="space-y-4">
          <DialogHeader>
            <DialogTitle className="flex items-center gap-2">
              <CheckCircle2 className="h-5 w-5 text-warning" />
              {t('pendingConfirmation.dialogTitle')}
            </DialogTitle>
            <DialogDescription>
              {transaction.description ||
                transaction.payee ||
                t('pendingConfirmation.dialogSubtitle')}
            </DialogDescription>
          </DialogHeader>

          <div className="space-y-2">
            <label
              htmlFor="confirm-category-select"
              className="block text-sm font-medium text-text-primary"
            >
              {t('pendingConfirmation.categoryLabel')}
            </label>
            <CategorySelect
              id="confirm-category-select"
              value={categoryId}
              onValueChange={setCategoryId}
              allowCreateInline
              placeholder={t('pendingConfirmation.categoryPlaceholder')}
            />
          </div>

          <div className="rounded-lg border border-border bg-surface-elevated/40 p-3 space-y-3">
            <label className="flex cursor-pointer items-center gap-2 text-sm font-medium text-text-primary">
              <input
                type="checkbox"
                checked={createRule}
                onChange={event => setCreateRule(event.target.checked)}
              />
              {t('pendingConfirmation.createRuleToggle')}
            </label>

            {createRule && (
              <div className="space-y-3 pt-1">
                <div className="grid grid-cols-2 gap-2">
                  <button
                    type="button"
                    onClick={() => setMatchMode('EXACT')}
                    className={`rounded-md border px-3 py-2 text-left text-xs transition-colors ${
                      matchMode === 'EXACT'
                        ? 'border-primary bg-primary/10 text-text-primary font-medium'
                        : 'border-border text-text-secondary hover:bg-surface'
                    }`}
                  >
                    <div>{t('pendingConfirmation.matchExact')}</div>
                    <div className="text-[11px] opacity-80">
                      {t('pendingConfirmation.matchExactHint')}
                    </div>
                  </button>
                  <button
                    type="button"
                    onClick={() => setMatchMode('CONTAINS')}
                    className={`rounded-md border px-3 py-2 text-left text-xs transition-colors ${
                      matchMode === 'CONTAINS'
                        ? 'border-primary bg-primary/10 text-text-primary font-medium'
                        : 'border-border text-text-secondary hover:bg-surface'
                    }`}
                  >
                    <div>{t('pendingConfirmation.matchContains')}</div>
                    <div className="text-[11px] opacity-80">
                      {t('pendingConfirmation.matchContainsHint')}
                    </div>
                  </button>
                </div>

                <div className="space-y-1">
                  <label
                    htmlFor="confirm-rule-match-text"
                    className="block text-xs font-medium text-text-secondary"
                  >
                    {t('pendingConfirmation.matchTextLabel')}
                  </label>
                  <Input
                    id="confirm-rule-match-text"
                    value={matchText}
                    onChange={event => setMatchText(event.target.value)}
                    placeholder={t('pendingConfirmation.matchTextPlaceholder')}
                  />
                </div>

                <label className="flex cursor-pointer items-center gap-2 text-xs text-text-secondary">
                  <input
                    type="checkbox"
                    checked={applyToOtherPending}
                    onChange={event => setApplyToOtherPending(event.target.checked)}
                  />
                  {t('pendingConfirmation.applyToOtherPending')}
                </label>
              </div>
            )}
          </div>

          {errorMessage && (
            <p role="alert" className="text-sm text-error">
              {errorMessage}
            </p>
          )}

          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>
              {t('form.cancel')}
            </Button>
            <Button type="submit" isLoading={confirmMutation.isPending}>
              {t('pendingConfirmation.confirmButton')}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
