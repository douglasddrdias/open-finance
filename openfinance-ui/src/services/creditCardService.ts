import apiClient from '@/services/apiClient';
import type {
  CreditCardOverview,
  CreditCardStatementDetail,
  CreditCardStatementSummary,
  InstallmentCommitmentMonth,
  LinkStatementPaymentRequest,
  PayCreditCardStatementRequest,
} from '@/types/creditCard';
import type { Transaction } from '@/types/transaction';

export const creditCardService = {
  async listCards(): Promise<CreditCardOverview[]> {
    const { data } = await apiClient.get<CreditCardOverview[]>('/credit-cards');
    return data;
  },

  async getCardOverview(accountId: number): Promise<CreditCardOverview> {
    const { data } = await apiClient.get<CreditCardOverview>(`/credit-cards/${accountId}`);
    return data;
  },

  async listStatements(
    accountId: number,
    futureMonths = 6
  ): Promise<CreditCardStatementSummary[]> {
    const { data } = await apiClient.get<CreditCardStatementSummary[]>(
      `/credit-cards/${accountId}/statements`,
      { params: { futureMonths } }
    );
    return data;
  },

  async getStatementDetail(
    accountId: number,
    referenceMonth: string
  ): Promise<CreditCardStatementDetail> {
    const { data } = await apiClient.get<CreditCardStatementDetail>(
      `/credit-cards/${accountId}/statements/${referenceMonth}`
    );
    return data;
  },

  async ensureStatement(
    accountId: number,
    referenceMonth: string
  ): Promise<CreditCardStatementDetail> {
    const { data } = await apiClient.post<CreditCardStatementDetail>(
      `/credit-cards/${accountId}/statements/${referenceMonth}/ensure`
    );
    return data;
  },

  async getMonthlyCommitments(
    accountId: number,
    monthsAhead = 12
  ): Promise<InstallmentCommitmentMonth[]> {
    const { data } = await apiClient.get<InstallmentCommitmentMonth[]>(
      `/credit-cards/${accountId}/installments`,
      { params: { monthsAhead } }
    );
    return data;
  },

  async closeStatement(statementId: number): Promise<CreditCardStatementDetail> {
    const { data } = await apiClient.post<CreditCardStatementDetail>(
      `/credit-cards/statements/${statementId}/close`
    );
    return data;
  },

  async reopenStatement(statementId: number): Promise<CreditCardStatementDetail> {
    const { data } = await apiClient.post<CreditCardStatementDetail>(
      `/credit-cards/statements/${statementId}/reopen`
    );
    return data;
  },

  async payStatement(
    statementId: number,
    request: PayCreditCardStatementRequest
  ): Promise<CreditCardStatementDetail> {
    const { data } = await apiClient.post<CreditCardStatementDetail>(
      `/credit-cards/statements/${statementId}/pay`,
      request
    );
    return data;
  },

  async linkPayment(
    statementId: number,
    request: LinkStatementPaymentRequest
  ): Promise<CreditCardStatementDetail> {
    const { data } = await apiClient.post<CreditCardStatementDetail>(
      `/credit-cards/statements/${statementId}/link-payment`,
      request
    );
    return data;
  },

  async unlinkPayment(statementId: number, paymentId: number): Promise<CreditCardStatementDetail> {
    const { data } = await apiClient.delete<CreditCardStatementDetail>(
      `/credit-cards/statements/${statementId}/payments/${paymentId}`
    );
    return data;
  },

  async findCandidatePayments(statementId: number): Promise<Transaction[]> {
    const { data } = await apiClient.get<Transaction[]>(
      `/credit-cards/statements/${statementId}/candidate-payments`
    );
    return data;
  },
};
