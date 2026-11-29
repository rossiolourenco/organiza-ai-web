import { Routes } from "@angular/router";

import { FinancasPlaceholderComponent } from "./pages/financas-placeholder/financas-placeholder.component";

/**
 * Rotas lazy do módulo Finanças dentro do `AppShellComponent`.
 *
 * Nesta fase só existe a casca honesta; as telas de negócio chegam na Fase 1.
 */
export const FINANCAS_ROUTES: Routes = [
  { path: "", component: FinancasPlaceholderComponent },
];
