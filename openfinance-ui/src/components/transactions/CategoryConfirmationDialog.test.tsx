import { describe, it, expect, vi, beforeEach } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { renderWithProviders, mockAuthentication } from '@/test/test-utils';
import { CategoryConfirmationDialog } from './CategoryConfirmationDialog';
import type { Transaction } from '@/types/transaction';

const mutateAsync = vi.fn();

vi.mock('@/hooks/useTransactions', async () => {
  const actual =
    await vi.importActual<typeof import('@/hooks/useTransactions')>('@/hooks/useTransactions');
  return {
    ...actual,
    useConfirmPendingCategory: () => ({
      mutateAsync,
      isPending: false,
    }),
  };
});

vi.mock('@/components/ui/CategorySelect', () => ({
  CategorySelect: ({
    id,
    value,
    onValueChange,
  }: {
    id?: string;
    value?: number;
    onValueChange: (val: number | undefined) => void;
  }) => (
    <select
      id={id}
      aria-label="Category"
      value={value ?? ''}
      onChange={e => onValueChange(e.target.value ? Number(e.target.value) : undefined)}
    >
      <option value="">Select</option>
      <option value="20">Saúde &gt; Medicamentos</option>
    </select>
  ),
}));

const pendingTransaction: Transaction = {
  id: 42,
  userId: 1,
  accountId: 3,
  type: 'EXPENSE',
  amount: 55.9,
  currency: 'BRL',
  date: '2025-11-10',
  description: 'DROGARIA ARAUJO BH',
  payee: 'DROGARIA ARAUJO',
  pendingConfirmation: true,
  isReconciled: false,
  isDeleted: false,
  createdAt: '2025-11-10T10:00:00Z',
};

describe('CategoryConfirmationDialog', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockAuthentication();
    mutateAsync.mockResolvedValue({ confirmedCount: 1, autoConfirmedByRuleCount: 2 });
  });

  it('submits selected category with a CONTAINS rule and applies to other pending rows', async () => {
    const onClose = vi.fn();
    renderWithProviders(
      <CategoryConfirmationDialog transaction={pendingTransaction} onClose={onClose} />
    );

    fireEvent.change(screen.getByLabelText('Category'), { target: { value: '20' } });
    fireEvent.click(screen.getByRole('button', { name: /contains text/i }));
    fireEvent.change(screen.getByDisplayValue('DROGARIA ARAUJO'), {
      target: { value: 'Drogaria' },
    });
    fireEvent.click(screen.getByRole('button', { name: /confirm category/i }));

    await waitFor(() =>
      expect(mutateAsync).toHaveBeenCalledWith({
        transactionIds: [42],
        categoryId: 20,
        createRule: {
          mode: 'CONTAINS',
          matchText: 'Drogaria',
          applyToOtherPending: true,
        },
      })
    );
    expect(onClose).toHaveBeenCalled();
  });
});
