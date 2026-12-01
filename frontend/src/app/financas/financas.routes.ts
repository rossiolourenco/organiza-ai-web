import { Routes } from "@angular/router";

import { CategoriasFinanceirasComponent } from "./pages/categorias/categorias.component";
import { ContasComponent } from "./pages/contas/contas.component";
import { LancamentosFinanceirosComponent } from "./pages/lancamentos/lancamentos.component";
import { ResumoFinanceiroComponent } from "./pages/resumo/resumo.component";

/**
 * Rotas lazy do módulo Finanças dentro do `AppShellComponent`.
 *
 * As telas de negócio da Fase 1 entram aqui conforme as tarefas: `/financas` abre a lista de contas (F1-T01),
 * `/financas/resumo` o dashboard (F1-T08), `/financas/lancamentos` registra receitas/despesas (F1-T03) e
 * `/financas/categorias` o CRUD de categorias (F1-T02). A entrada do módulo continua sendo `contas` (D27) e o
 * resumo é alcançado pela sub-navegação `FinancasNavComponent` (D257).
 */
export const FINANCAS_ROUTES: Routes = [
  { path: "", pathMatch: "full", redirectTo: "contas" },
  { path: "resumo", component: ResumoFinanceiroComponent },
  { path: "contas", component: ContasComponent },
  { path: "lancamentos", component: LancamentosFinanceirosComponent },
  { path: "categorias", component: CategoriasFinanceirasComponent },
];
