package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.dominio.CalculadoraSaldo;
import br.com.organizaai.backend.financas.dominio.Dinheiro;
import br.com.organizaai.backend.financas.dominio.ErroCampo;
import br.com.organizaai.backend.financas.dominio.EstouroAritmeticoException;
import br.com.organizaai.backend.financas.dominio.Moeda;
import br.com.organizaai.backend.financas.dominio.MoedaInvalidaException;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.model.ContaFinanceira;
import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.repository.ContaFinanceiraRepository;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository;
import br.com.organizaai.backend.financas.repository.LancamentoFinanceiroRepository.SomatorioLancamento;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Saldos realizado e previsto do espaço (RF-012, RN-010..015; F1-T05).
 *
 * <p><b>Leitura pura:</b> abre transação somente leitura, define o contexto de RLS
 * ({@code app.usuario_id}/{@code app.espaco_id}) e nunca enxerga outro espaço (ADR-0005/ADR-0006). Nenhuma
 * trilha, chave de idempotência ou lock: a rota não tem efeito.</p>
 *
 * <p><b>"Hoje" (RN-080):</b> é o dia no fuso do espaço ({@code espacos.fuso}), com um {@link Clock} injetável
 * (construtor de teste com relógio fixo). A data pedida, quando informada, vale para os dois saldos; o previsto é
 * ancorado no realizado de <b>hoje</b>, como a RN-011 manda.</p>
 *
 * <p><b>Cálculo:</b> por conta, duas ou três consultas agregadas (pagos até a data, pagos até hoje quando difere e
 * pendentes com {@code data <= limite}), com a âncora dupla do realizado (`data` e `pagoEm` a partir de
 * {@code data_saldo_inicial}) e a da competência no pendente (RN-014) aplicadas no SQL; o sinal de cada grupo vem de
 * {@link SinalLancamento} (RN-012) e a fórmula final de {@link CalculadoraSaldo#compor} — nenhuma soma de
 * lançamentos carregados na memória. A função de referência {@link CalculadoraSaldo#calcular} é comparada com
 * esta consulta no teste HTTP.</p>
 *
 * <p><b>Contas arquivadas (RN-015):</b> ficam fora da lista e do total por padrão; com
 * {@code incluirArquivadas=true} entram na lista e o total passa a somar exatamente as contas devolvidas. Os
 * totais acumulam com {@link Dinheiro} (centavos + moeda; estouro falha alto).</p>
 *
 * <p><b>Estouro aritmético na leitura (D165):</b> um {@link EstouroAritmeticoException} só pode vir de valor
 * <b>gravado</b> (saldo inicial ou lançamento), nunca da entrada desta rota. Como dado do banco é falha de
 * servidor (D160/D161), ele é convertido em {@link IllegalStateException} — 500 genérico com correlação — em vez de
 * vazar o 422 de domínio para o cliente.</p>
 */
@Service
public class SaldoFinanceiroService {

    private final ContaFinanceiraRepository contas;
    private final LancamentoFinanceiroRepository lancamentos;
    private final EspacoRepository espacos;
    private final ContextoEspacoRls contextoRls;
    private final Clock relogio;

    @Autowired
    public SaldoFinanceiroService(ContaFinanceiraRepository contas, LancamentoFinanceiroRepository lancamentos,
                                  EspacoRepository espacos, ContextoEspacoRls contextoRls, Clock relogio) {
        this.contas = contas;
        this.lancamentos = lancamentos;
        this.espacos = espacos;
        this.contextoRls = contextoRls;
        this.relogio = relogio;
    }

    /**
     * Calcula os saldos de todas as contas do espaço.
     *
     * @param data              data de referência (nula = hoje no fuso do espaço)
     * @param incluirArquivadas inclui as contas arquivadas na lista e no total (padrão do chamador: {@code false})
     * @throws ValorInvalidoException  data fora de 0001–9999 (defesa em profundidade; a borda valida antes)
     * @throws IllegalStateException   espaço ausente, fuso inválido, agregado incoerente ou estouro aritmético de
     *                                 valor gravado (D165; falha alta em vez de 422 de entrada)
     */
    @Transactional(readOnly = true)
    public SaldosDoEspaco calcular(Long usuarioId, Long espacoId, LocalDate data, boolean incluirArquivadas) {
        contextoRls.definirUsuario(usuarioId);
        contextoRls.definirEspaco(espacoId);

        Espaco espaco = espacos.findById(espacoId).orElseThrow(() -> new IllegalStateException(
            "Espaço " + espacoId + " não encontrado no cálculo de saldos."));
        ZoneId fuso = fuso(espaco);
        LocalDate hoje = LocalDate.now(relogio.withZone(fuso));
        LocalDate referencia = data == null ? hoje : dataCalendario(data);
        Moeda moeda = moeda(espaco.getMoedaPadrao(), "espaço " + espacoId);

        List<ContaFinanceira> doEspaco = incluirArquivadas
            ? contas.findByEspacoIdOrderByNomeAsc(espacoId)
            : contas.findByEspacoIdAndArquivadoEmIsNullOrderByNomeAsc(espacoId);

        List<SaldosDoEspaco.SaldoDeConta> saldos = new ArrayList<>(doEspaco.size());
        Dinheiro totalRealizado = Dinheiro.zero(moeda);
        Dinheiro totalPrevisto = Dinheiro.zero(moeda);
        try {
            for (ContaFinanceira conta : doEspaco) {
                CalculadoraSaldo.Saldo saldo = saldoDaConta(espacoId, conta, moeda, hoje, referencia);
                saldos.add(new SaldosDoEspaco.SaldoDeConta(conta, saldo.realizado(), saldo.previsto()));
                totalRealizado = totalRealizado.somar(saldo.realizado());
                totalPrevisto = totalPrevisto.somar(saldo.previsto());
            }
        } catch (EstouroAritmeticoException estouro) {
            throw falhaAlta("Estouro aritmético no cálculo de saldos do espaço " + espacoId
                + ": saldo inicial ou lançamento gravado fora do intervalo de long em centavos.", estouro);
        }
        return new SaldosDoEspaco(hoje, referencia, moeda, saldos, totalRealizado, totalPrevisto);
    }

    /**
     * Saldo de uma conta: realizado até a data pedida, previsto ancorado no realizado de hoje. Quando a data pedida
     * é o próprio hoje, a consulta do realizado é reaproveitada (duas consultas em vez de três).
     *
     * <p><b>Dado corrompido falha alto antes da consulta:</b> a conta precisa estar na moeda do espaço (uma moeda
     * até a F4-T03) e ter a data do saldo inicial. Sem essas guardas, a soma lançaria 422 de entrada para um dado
     * do banco e o JPQL compararia {@code pagoEm >= null}, devolvendo vazio em silêncio (D160/D161).</p>
     */
    private CalculadoraSaldo.Saldo saldoDaConta(Long espacoId, ContaFinanceira conta, Moeda moedaEspaco,
                                                LocalDate hoje, LocalDate referencia) {
        Moeda moedaConta = moeda(conta.getMoeda(), "conta " + conta.getId());
        if (moedaConta != moedaEspaco) {
            throw new IllegalStateException("Moeda da conta " + conta.getId() + " (" + moedaConta.codigo()
                + ") difere da moeda do espaço " + espacoId + " (" + moedaEspaco.codigo() + ").");
        }
        LocalDate dataSaldoInicial = conta.getDataSaldoInicial();
        if (dataSaldoInicial == null) {
            throw new IllegalStateException("Conta " + conta.getId() + " sem data de saldo inicial.");
        }
        Dinheiro pagosAteReferencia = pagos(espacoId, conta, dataSaldoInicial, referencia, moedaConta);
        Dinheiro pagosAteHoje = hoje.equals(referencia) ? pagosAteReferencia
            : pagos(espacoId, conta, dataSaldoInicial, hoje, moedaConta);
        Dinheiro pendentesAteReferencia = pendentes(espacoId, conta, dataSaldoInicial, referencia, moedaConta);
        return CalculadoraSaldo.compor(Dinheiro.de(conta.getSaldoInicialCentavos(), moedaConta),
            pagosAteReferencia, pagosAteHoje, pendentesAteReferencia);
    }

    private Dinheiro pagos(Long espacoId, ContaFinanceira conta, LocalDate dataSaldoInicial, LocalDate limite,
                           Moeda moeda) {
        return somarAssinado(lancamentos.somarPagosPorTipo(
            espacoId, conta.getId(), dataSaldoInicial, limite), moeda);
    }

    private Dinheiro pendentes(Long espacoId, ContaFinanceira conta, LocalDate dataSaldoInicial, LocalDate limite,
                               Moeda moeda) {
        return somarAssinado(lancamentos.somarPendentesPorTipo(
            espacoId, conta.getId(), dataSaldoInicial, limite), moeda);
    }

    /**
     * Aplica o sinal de RN-012 sobre as somas agrupadas e acumula em {@link Dinheiro} (estouro falha alto). O
     * {@code multiplyExact} do sinal também pode estourar ({@code Long.MIN_VALUE}); vira o mesmo
     * {@link EstouroAritmeticoException} para a leitura tratar todo estouro de dado gravado num único ponto (D165).
     */
    private static Dinheiro somarAssinado(List<SomatorioLancamento> somatorios, Moeda moeda) {
        Dinheiro total = Dinheiro.zero(moeda);
        for (SomatorioLancamento somatorio : somatorios) {
            if (somatorio.getTotal() == null) {
                throw new IllegalStateException("Agregado de lançamento sem total no cálculo de saldo.");
            }
            long sinal = SinalLancamento.sinal(somatorio.getTipo(), somatorio.getDirecao(),
                somatorio.getDirecaoAjuste());
            long assinado;
            try {
                assinado = Math.multiplyExact(somatorio.getTotal(), sinal);
            } catch (ArithmeticException estouro) {
                throw new EstouroAritmeticoException(
                    "Sinal do agregado de lançamento excede o limite em centavos.");
            }
            total = total.somar(Dinheiro.de(assinado, moeda));
        }
        return total;
    }

    /** Fuso do espaço (RN-080); valor inválido no banco falha alto, nunca calcula "hoje" no fuso errado. */
    private static ZoneId fuso(Espaco espaco) {
        String texto = espaco.getFuso();
        if (texto == null || texto.isBlank()) {
            throw new IllegalStateException("Espaço " + espaco.getId() + " sem fuso definido.");
        }
        try {
            return ZoneId.of(texto);
        } catch (DateTimeException falha) {
            throw new IllegalStateException(
                "Fuso inválido no espaço " + espaco.getId() + ": " + texto + ".", falha);
        }
    }

    /** Moeda vinda do banco: código desconhecido é dado corrompido (500), nunca 400 de entrada. */
    private static Moeda moeda(String codigo, String contexto) {
        try {
            return Moeda.de(codigo);
        } catch (MoedaInvalidaException falha) {
            throw falhaAlta("Moeda inválida no " + contexto + ": " + codigo + ".", falha);
        }
    }

    /**
     * Falha alta de valor lido do banco (D160/D161/D165). O erro original fica como <b>suprimido</b>, nunca como
     * causa: o {@code ExceptionHandlerExceptionResolver} do Spring procura handler também na cadeia de causas, e
     * um {@link ErroDominio} ali faria o 500 virar o status de domínio (422/400), culpando a requisição por um
     * estado gravado. O suprimido preserva o contexto para o log sem esse efeito.
     */
    private static IllegalStateException falhaAlta(String mensagem, RuntimeException original) {
        IllegalStateException falha = new IllegalStateException(mensagem);
        falha.addSuppressed(original);
        return falha;
    }

    /** Defesa em profundidade da data de referência (a borda valida o ISO e o intervalo). */
    private static LocalDate dataCalendario(LocalDate data) {
        if (data.getYear() < 1 || data.getYear() > 9999) {
            throw new ValorInvalidoException("Data inválida. Use AAAA-MM-DD.",
                List.of(new ErroCampo("data", "Data inválida. Use AAAA-MM-DD.")));
        }
        return data;
    }
}
