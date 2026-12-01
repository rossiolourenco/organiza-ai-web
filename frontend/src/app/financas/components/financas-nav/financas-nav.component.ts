import { Component } from "@angular/core";
import { RouterLink, RouterLinkActive } from "@angular/router";

/**
 * Sub-navegação do módulo Finanças (F1-T02-web; Resumo desde a F1-T08-web).
 *
 * O seletor de módulo e a bottom nav apontam para `/financas` (que abre Contas, D27); daí o usuário alterna entre
 * Resumo, Contas, Lançamentos e Categorias sem voltar para a URL. O resumo entra como primeira tela de leitura do
 * módulo (D257), sem tocar no seletor de módulo/bottom nav do shell nem no menu de Tarefas. A lista de itens é fixa
 * e cresce junto das próximas telas da Fase 1.
 */
@Component({
  selector: "app-financas-nav",
  standalone: true,
  imports: [RouterLink, RouterLinkActive],
  templateUrl: "./financas-nav.component.html",
  styleUrl: "./financas-nav.component.css",
})
export class FinancasNavComponent {}
