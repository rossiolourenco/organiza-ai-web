import { Component } from "@angular/core";
import { RouterLink, RouterLinkActive } from "@angular/router";

/**
 * Sub-navegação do módulo Finanças (F1-T02-web).
 *
 * O seletor de módulo e a bottom nav apontam para `/financas` (que abre Contas); a partir da segunda tela de
 * negócio, o usuário precisa alternar entre elas sem voltar para a URL. A lista de itens é fixa e cresce junto das
 * próximas telas da Fase 1 — nada do menu de Tarefas é tocado aqui.
 */
@Component({
  selector: "app-financas-nav",
  standalone: true,
  imports: [RouterLink, RouterLinkActive],
  templateUrl: "./financas-nav.component.html",
  styleUrl: "./financas-nav.component.css",
})
export class FinancasNavComponent {}
