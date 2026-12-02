import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ExcluirContaComponent } from './excluir-conta.component';

function criar(): HTMLElement {
  TestBed.configureTestingModule({
    imports: [ExcluirContaComponent],
    providers: [provideRouter([])],
  });
  const fixture = TestBed.createComponent(ExcluirContaComponent);
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

describe('ExcluirContaComponent', () => {
  it('lista cada dado financeiro removido junto da conta', () => {
    const texto = criar().textContent ?? '';
    expect(texto).toContain('Excluir conta e dados');
    expect(texto).toContain('Espaço financeiro');
    expect(texto).toContain('contas');
    expect(texto).toContain('categorias');
    expect(texto).toContain('lançamentos');
    expect(texto).toContain('transferências');
    expect(texto).toContain('ajustes');
    expect(texto).toContain('saldos');
    expect(texto).toContain('trilha de auditoria financeira');
  });

  it('mantém o aviso de retenção real e a exclusão assistida verificada', () => {
    const elemento = criar();
    const texto = elemento.textContent ?? '';
    expect(texto).toContain('30 dias');
    expect(texto).toContain('conforme o ciclo de vida configurado');
    expect(texto).toContain('6 meses');
    expect(texto).toContain('tentativas de login');
    expect(texto).toContain('sessões');
    expect(texto).toContain('autoria da auditoria administrativa');
    expect(texto).toContain('e-mail cadastrado');
    expect(texto).toContain('verificação de identidade');
    expect(texto).toContain('15 dias');
    expect(texto).toContain('fica registrado');
    expect(texto).toContain('Esta página orienta a exclusão');
    expect(texto).not.toContain('registros de segurança são mantidos por até 6 meses');
    const links = Array.from(elemento.querySelectorAll('a')).map((link) => link.getAttribute('href'));
    expect(links).toContain('/privacidade');
    expect(links).toContain('/termos');
  });
});
