import { inject } from "@angular/core";
import { CanActivateFn, Router } from "@angular/router";
import { map } from "rxjs";

import { ModulosService } from "../services/modulos.service";

/**
 * Libera as rotas de Finanças somente quando `GET /api/modulos` anuncia `financas=true`.
 *
 * Com a flag desligada (ou falha da chamada, que o serviço resolve como desligada) a rota não é oferecida: o
 * usuário volta para `/home`, sem tela de "módulo não disponível" e sem revelar que o módulo existe.
 */
export const financasGuard: CanActivateFn = () => {
  const modulos = inject(ModulosService);
  const router = inject(Router);

  return modulos.carregar().pipe(
    map((estado) => (estado.financas ? true : router.createUrlTree(["/home"]))),
  );
};
