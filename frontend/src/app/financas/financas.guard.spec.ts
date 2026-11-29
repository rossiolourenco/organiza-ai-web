import { TestBed } from "@angular/core/testing";
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { UrlTree, provideRouter } from "@angular/router";
import { Observable, of } from "rxjs";

import { financasGuard } from "./financas.guard";
import { ModulosService } from "../services/modulos.service";

describe("financasGuard", () => {
  function executar(habilitado: boolean): Observable<boolean | UrlTree> {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: ModulosService,
          useValue: { carregar: () => of({ tarefas: true, financas: habilitado }) },
        },
      ],
    });

    return TestBed.runInInjectionContext(
      () => financasGuard({} as never, {} as never),
    ) as Observable<boolean | UrlTree>;
  }

  it("libera /financas quando Finanças está habilitado", (done) => {
    executar(true).subscribe((resultado) => {
      expect(resultado).toBeTrue();
      done();
    });
  });

  it("redireciona para /home quando a flag está desligada", (done) => {
    executar(false).subscribe((resultado) => {
      expect(resultado instanceof UrlTree).toBeTrue();
      expect((resultado as UrlTree).toString()).toBe("/home");
      done();
    });
  });

  it("redireciona para /home quando a leitura de módulos falha (falha fechada)", (done) => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);

    const resultado$ = TestBed.runInInjectionContext(
      () => financasGuard({} as never, {} as never),
    ) as Observable<boolean | UrlTree>;

    resultado$.subscribe((resultado) => {
      expect(resultado instanceof UrlTree).toBeTrue();
      expect((resultado as UrlTree).toString()).toBe("/home");
      http.verify();
      done();
    });

    http.expectOne((requisicao) => requisicao.url.endsWith("/api/modulos"))
      .flush({}, { status: 503, statusText: "Indisponível" });
  });
});
