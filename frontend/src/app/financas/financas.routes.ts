import { Routes } from "@angular/router";

import { CategoriasFinanceirasComponent } from "./pages/categorias/categorias.component";
import { ContasComponent } from "./pages/contas/contas.component";
import { LancamentosFinanceirosComponent } from "./pages/lancamentos/lancamentos.component";

/**
 * Rotas lazy do módulo Finanças dentro do `AppShellComponent`.
 *
 * As telas de negócio da Fase 1 entram aqui conforme as tarefas: `/financas` abre a lista de contas (F1-T01),
 * `/financas/lancamentos` registra receitas/despesas (F1-T03) e `/financas/categorias` o CRUD de categorias
 * (F1-T02). A sub-navegação do módulo é o `FinancasNavComponent`.
 */
export const FINANCAS_ROUTES: Routes = [
  { path: "", pathMatch: "full", redirectTo: "contas" },
  { path: "contas", component: ContasComponent },
  { path: "lancamentos", component: LancamentosFinanceirosComponent },
  { path: "categorias", component: CategoriasFinanceirasComponent },
];
