package br.com.organizaai.backend.financas.service;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

/**
 * Gerenciador de transações para os testes de unidade do expurgo de PII: não abre conexão, só cria um
 * {@link SimpleTransactionStatus} para o {@code TransactionTemplate} executar o bloco. O comportamento de banco é
 * coberto no H2 ({@code ExpurgoPiiAuditoriaTests}) e no PostgreSQL ({@code PostgresIntegrationTests}).
 */
public final class TransacaoFalsa implements PlatformTransactionManager {

    @Override
    public TransactionStatus getTransaction(TransactionDefinition definicao) {
        return new SimpleTransactionStatus();
    }

    @Override
    public void commit(TransactionStatus status) {
        // sem banco: nada a confirmar
    }

    @Override
    public void rollback(TransactionStatus status) {
        // sem banco: nada a desfazer
    }
}
