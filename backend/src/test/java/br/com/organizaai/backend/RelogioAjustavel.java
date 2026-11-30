package br.com.organizaai.backend;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/**
 * Relógio controlado da suíte HTTP/PostgreSQL de saldos (F1-T05).
 *
 * <p>O serviço recebe um {@link Clock} por injeção (RN-080); o teste HTTP substitui o bean de produção por
 * este objeto e ajusta o instante em cada cenário. Assim o "hoje" nunca depende da data da máquina que roda a
 * suíte, e o mesmo teste passa com relógio fixo no passado e no futuro.</p>
 *
 * <p>O estado é mutável de propósito, mas o teste que o usa roda em série (JUnit padrão) e restaura o instante
 * padrão antes de cada caso.</p>
 */
final class RelogioAjustavel extends Clock {

    private final ZoneId fuso;
    private Instant instante;

    RelogioAjustavel(Instant instante, ZoneId fuso) {
        if (instante == null || fuso == null) {
            throw new IllegalArgumentException("Relógio de teste exige instante e fuso.");
        }
        this.instante = instante;
        this.fuso = fuso;
    }

    /** Ajusta o instante corrente a partir de um texto ISO-8601 em UTC. */
    void ajustar(String instanteIso) {
        this.instante = Instant.parse(instanteIso);
    }

    @Override
    public ZoneId getZone() {
        return fuso;
    }

    @Override
    public Clock withZone(ZoneId zona) {
        return new RelogioAjustavel(instante, zona);
    }

    @Override
    public Instant instant() {
        return instante;
    }
}
