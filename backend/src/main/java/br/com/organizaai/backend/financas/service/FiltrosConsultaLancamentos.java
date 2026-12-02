package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.dominio.CursorLancamentos;
import br.com.organizaai.backend.financas.dominio.StatusLancamento;
import br.com.organizaai.backend.financas.model.TipoLancamento;

import java.time.LocalDate;

/**
 * Filtros já convertidos da consulta de lançamentos (F1-T06, RF-032).
 *
 * <p>A borda faz o parsing (erros de campo em {@code VALOR_INVALIDO}) e o serviço revalida a faixa de datas,
 * {@code de <= ate}, o limite e a positividade dos ids antes de consultar. {@code categoriaId} é o id escolhido;
 * a resolução de raiz → filhas acontece no serviço, no espaço do usuário.</p>
 */
public record FiltrosConsultaLancamentos(

    LocalDate de,
    LocalDate ate,
    Long contaId,
    Long categoriaId,
    StatusLancamento status,
    TipoLancamento tipo,
    String texto,
    int limite,
    CursorLancamentos cursor
) {
}
