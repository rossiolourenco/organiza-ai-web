import { Component } from "@angular/core";
import { RouterLink } from "@angular/router";

import { ModulosService } from "../../../services/modulos.service";

/**
 * Casca do módulo Finanças (F0-T04): honesta e sem dado fictício.
 *
 * Sem rota desde a F1-T01: `/financas` redireciona para `contas`, a primeira tela real do módulo. O arquivo é
 * mantido apenas como histórico desta entrega; a remoção do arquivo é feita no wrap-up da fase.
 */
@Component({
  selector: "app-financas-placeholder",
  standalone: true,
  imports: [RouterLink],
  templateUrl: "./financas-placeholder.component.html",
  styleUrl: "./financas-placeholder.component.css",
})
export class FinancasPlaceholderComponent {
  constructor(private modulos: ModulosService) {}

  /** Voltar pela casca também escolhe Tarefas, para o próximo acesso não reabrir Finanças. */
  voltarParaTarefas(): void {
    this.modulos.definirUltimoModulo("tarefas");
  }
}
