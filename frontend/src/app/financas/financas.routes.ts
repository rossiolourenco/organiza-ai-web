import { Routes } from "@angular/router";

import { ContasComponent } from "./pages/contas/contas.component";

/**
 * Rotas lazy do módulo Finanças dentro do `AppShellComponent`.
 *
 * A primeira tela de negócio é a de contas (F1-T01): `/financas` abre a lista de contas do espaço e as demais
 * telas (lançamentos, resumo, cartões…) entram nas próximas tarefas da Fase 1.
 */
export const FINANCAS_ROUTES: Routes = [
  { path: "", pathMatch: "full", redirectTo: "contas" },
  { path: "contas", component: ContasComponent },
];
