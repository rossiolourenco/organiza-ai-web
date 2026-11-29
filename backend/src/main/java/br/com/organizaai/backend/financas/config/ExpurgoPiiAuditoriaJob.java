package br.com.organizaai.backend.financas.config;

import br.com.organizaai.backend.financas.service.ExpurgoPiiAuditoriaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Primeiro job agendado do módulo (F1-T03, DD-03, ADR-0012): chama o expurgo de IP/UA da trilha a cada 24 h.
 *
 * <p>A primeira execução é 1 h após o start — não no boot, para não competir com a janela de deploy e para os
 * testes de contexto (que duram minutos) nunca dispararem o job. O agendamento só é ligado com a feature flag
 * ({@link FinancasAgendamentoConfig}); sem o módulo, não há trilha para expurgar e nenhum job roda.</p>
 *
 * <p>O job percorre os espaços no contexto de RLS (usuário → espaços → UPDATE escopado); duas instâncias podem
 * rodar juntas — o UPDATE condicional é idempotente e a segunda encontra 0 linhas (a trava distribuída da F2-T05
 * não é necessária para este job).</p>
 */
@Component
public class ExpurgoPiiAuditoriaJob {

    private static final Logger log = LoggerFactory.getLogger(ExpurgoPiiAuditoriaJob.class);

    private static final long UMA_HORA_MS = 60L * 60L * 1000L;
    private static final long UM_DIA_MS = 24L * UMA_HORA_MS;

    private final ExpurgoPiiAuditoriaService expurgo;

    public ExpurgoPiiAuditoriaJob(ExpurgoPiiAuditoriaService expurgo) {
        this.expurgo = expurgo;
    }

    /** Executa o expurgo; loga apenas a contagem (sem valor, descrição, e-mail, IP ou user-agent). */
    @Scheduled(initialDelay = UMA_HORA_MS, fixedDelay = UM_DIA_MS)
    public void executar() {
        int anonimizadas = expurgo.expurgar();
        if (anonimizadas > 0) {
            log.info("Expurgo de PII da auditoria financeira: {} linha(s) anonimizada(s).", anonimizadas);
        }
    }
}
