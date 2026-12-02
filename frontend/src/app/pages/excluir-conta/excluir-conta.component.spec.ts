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
  it('lista os dados financeiros removidos junto da conta', () => {
    const texto = criar().textContent ?? '';
    expect(texto).toContain('Excluir conta e dados');
    expect(texto).toContain('Espaço financeiro');
    expect(texto).toContain('lançamentos');
    expect(texto).toContain('transferências');
    expect(texto).toContain('ajustes');
    expect(texto).toContain('trilha de auditoria financeira');
  });

  it('mantém o aviso de retenção das cópias de segurança e dos registros', () => {
    const elemento = criar();
    const texto = elemento.textContent ?? '';
    expect(texto).toContain('30 dias');
    expect(texto).toContain('6 meses');
    const links = Array.from(elemento.querySelectorAll('a')).map((link) => link.getAttribute('href'));
    expect(links).toContain('/privacidade');
    expect(links).toContain('/termos');
  });
});
