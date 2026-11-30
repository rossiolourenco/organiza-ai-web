package br.com.organizaai.backend.financas.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Relógio do módulo Finanças (RN-080, F1-T05).
 *
 * <p>O "hoje" do saldo é o dia no fuso do espaço; o {@link Clock} fica num bean para o serviço receber o
 * relógio por injeção e o teste HTTP/PostgreSQL substituí-lo por um relógio fixo, sem depender da data da
 * máquina que roda a suíte. Em produção o bean é o relógio do sistema.</p>
 */
@Configuration(proxyBeanMethods = false)
public class RelogioConfig {

    /** Relógio padrão do processo; os testes sobrescrevem com um relógio controlado. */
    @Bean
    public Clock relogio() {
        return Clock.systemDefaultZone();
    }
}
