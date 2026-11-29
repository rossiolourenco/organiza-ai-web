import { Component } from "@angular/core";
import { RouterLink } from "@angular/router";

/**
 * Casca do módulo Finanças (F0-T04): honesta e sem dado fictício.
 *
 * Não chama `/api/financas/**` nem renderiza valores; as telas de negócio chegam na Fase 1.
 */
@Component({
  selector: "app-financas-placeholder",
  standalone: true,
  imports: [RouterLink],
  templateUrl: "./financas-placeholder.component.html",
  styleUrl: "./financas-placeholder.component.css",
})
export class FinancasPlaceholderComponent {}
