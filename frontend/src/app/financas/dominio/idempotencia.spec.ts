import { chaveIdempotencia } from "./idempotencia";

describe("chaveIdempotencia", () => {
  it("usa crypto.randomUUID quando o navegador oferece", () => {
    const chave = chaveIdempotencia({ randomUUID: () => "8b0d1d0a-0000-4000-8000-000000000000" });

    expect(chave).toBe("8b0d1d0a-0000-4000-8000-000000000000");
  });

  it("usa crypto.getRandomValues quando não há randomUUID (HTTP em rede local, D37)", () => {
    let chamadas = 0;
    const fonte = {
      getRandomValues: (destino: Uint8Array): Uint8Array => {
        chamadas += 1;
        destino.fill(chamadas);
        return destino;
      },
    };

    const primeira = chaveIdempotencia(fonte);
    const segunda = chaveIdempotencia(fonte);

    expect(primeira).toBe("01".repeat(16));
    expect(segunda).toBe("02".repeat(16));
    expect(chamadas).toBe(2);
    expect(primeira.length).toBe(32);
  });

  it("cai em tempo + contador só quando não existe Web Crypto nenhuma (último recurso)", () => {
    const primeira = chaveIdempotencia({});
    const segunda = chaveIdempotencia({});

    expect(primeira).toMatch(/^idem-[a-z0-9]+-[a-z0-9]{5}$/);
    expect(segunda).toMatch(/^idem-[a-z0-9]+-[a-z0-9]{5}$/);
    expect(primeira).not.toBe(segunda);
  });

  it("gera chaves diferentes para envios diferentes", () => {
    const chaves = new Set(Array.from({ length: 20 }, () => chaveIdempotencia()));

    expect(chaves.size).toBe(20);
    for (const chave of chaves) {
      expect(chave.length).toBeGreaterThanOrEqual(16);
    }
  });
});
