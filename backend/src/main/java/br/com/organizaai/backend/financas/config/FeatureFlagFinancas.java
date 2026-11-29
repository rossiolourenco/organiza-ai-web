package br.com.organizaai.backend.financas.config;

import br.com.organizaai.backend.config.ModuloHabilitado;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Ponto único de leitura da feature flag do módulo Finanças (ADR-0002, RNF-15).
 *
 * <p>O valor é lido uma vez na inicialização e o bean é imutável: ligar ou desligar o módulo exige
 * reinício do backend, o que mantém a decisão auditável e igual em todo o processo.</p>
 */
@Component
public class FeatureFlagFinancas implements ModuloHabilitado {

    public static final String MODULO = "financas";

    private final boolean habilitado;

    public FeatureFlagFinancas(@Value("${app.modulos.financas.habilitado:false}") boolean habilitado) {
        this.habilitado = habilitado;
    }

    @Override
    public String id() {
        return MODULO;
    }

    @Override
    public boolean habilitado() {
        return habilitado;
    }
}
