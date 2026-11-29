import { chaveIdempotencia } from "./idempotencia";

describe("chaveIdempotencia", () => {
  it("usa crypto.randomUUID quando o navegador oferece", () => {
    const chave = chaveIdempotencia({ randomUUID: () => "8b0d1d0a-0000-4000-8000-000000000000" });

    expect(chave).toBe("8b0d1d0a-0000-4000-8000-000000000000");
  });

  it("cai em identificador próprio quando não há randomUUID (HTTP em rede local)", () => {
    const primeira = chaveIdempotencia({});
    const segunda = chaveIdempotencia({});

    expect(primeira).toMatch(/^idem-[a-z0-9]+-[a-z0-9]{10}$/);
    expect(segunda).toMatch(/^idem-[a-z0-9]+-[a-z0-9]{10}$/);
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
