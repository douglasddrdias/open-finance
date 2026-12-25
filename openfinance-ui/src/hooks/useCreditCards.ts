import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { creditCardService } from '@/services/creditCardService';
import type {
  LinkStatementPaymentRequest,
  PayCreditCardStatementRequest,
} from '@/types/creditCard';

export const creditCardKeys = {
  all: ['credit-cards'] as const,
  overview: (accountId: number) => [...creditCardKeys.all, 'overview', accountId] as const,
  statements: (accountId: number) => [...creditCardKeys.all, 'statements', accountId] as const,
  detail: (accountId: number, referenceMonth: string) =>
    [...creditCardKeys.all, 'detail', accountId, referenceMonth] as const,
  commitments: (accountId: number) => [...creditCardKeys.all, 'commitments', accountId] as const,
  candidates: (statementId: number) => [...creditCardKeys.all, 'candidates', statementId] as const,
};

export function useCreditCards() {
  return useQuery({
    queryKey: creditCardKeys.all,
    queryFn: () => creditCardService.listCards(),
  });
}

export function useCreditCardStatements(accountId: number | null, futureMonths = 6) {
  return useQuery({
    queryKey: accountId ? creditCardKeys.statements(accountId) : ['credit-cards', 'statements', 'none'],
    queryFn: () => creditCardService.listStatements(accountId!, futureMonths),
    enabled: accountId !== null,
  });
}

export function useCreditCardStatementDetail(
  accountId: number | null,
  referenceMonth: string | null
) {
  return useQuery({
    queryKey:
      accountId && referenceMonth
        ? creditCardKeys.detail(accountId, referenceMonth)
        : ['credit-cards', 'detail', 'none'],
    queryFn: () => creditCardService.getStatementDetail(accountId!, referenceMonth!),
    enabled: accountId !== null && referenceMonth !== null,
  });
}

export function useCreditCardCommitments(accountId: number | null, monthsAhead = 12) {
  return useQuery({
    queryKey: accountId ? creditCardKeys.commitments(accountId) : ['credit-cards', 'commitments', 'none'],
    queryFn: () => creditCardService.getMonthlyCommitments(accountId!, monthsAhead),
    enabled: accountId !== null,
  });
}

export function useCandidateStatementPayments(statementId: number | null, enabled = true) {
  return useQuery({
    queryKey: statementId ? creditCardKeys.candidates(statementId) : ['credit-cards', 'candidates', 'none'],
    queryFn: () => creditCardService.findCandidatePayments(statementId!),
    enabled: statementId !== null && enabled,
  });
}

function invalidateCreditCardQueries(queryClient: ReturnType<typeof useQueryClient>) {
  queryClient.invalidateQueries({ queryKey: creditCardKeys.all });
  queryClient.invalidateQueries({ queryKey: ['accounts'] });
  queryClient.invalidateQueries({ queryKey: ['transactions'] });
}

export function useEnsureCreditCardStatement() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ accountId, referenceMonth }: { accountId: number; referenceMonth: string }) =>
      creditCardService.ensureStatement(accountId, referenceMonth),
    onSuccess: () => invalidateCreditCardQueries(queryClient),
  });
}

export function useCloseStatement() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (statementId: number) => creditCardService.closeStatement(statementId),
    onSuccess: () => invalidateCreditCardQueries(queryClient),
  });
}

export function useReopenStatement() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (statementId: number) => creditCardService.reopenStatement(statementId),
    onSuccess: () => invalidateCreditCardQueries(queryClient),
  });
}

export function usePayStatement() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({
      statementId,
      request,
    }: {
      statementId: number;
      request: PayCreditCardStatementRequest;
    }) => creditCardService.payStatement(statementId, request),
    onSuccess: () => invalidateCreditCardQueries(queryClient),
  });
}

export function useLinkStatementPayment() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({
      statementId,
      request,
    }: {
      statementId: number;
      request: LinkStatementPaymentRequest;
    }) => creditCardService.linkPayment(statementId, request),
    onSuccess: () => invalidateCreditCardQueries(queryClient),
  });
}

export function useUnlinkStatementPayment() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ statementId, paymentId }: { statementId: number; paymentId: number }) =>
      creditCardService.unlinkPayment(statementId, paymentId),
    onSuccess: () => invalidateCreditCardQueries(queryClient),
  });
}
