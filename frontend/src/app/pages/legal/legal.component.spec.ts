import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ActivatedRoute } from '@angular/router';
import { LegalComponent } from './legal.component';

function criar(tipo: 'privacidade' | 'termos') {
  TestBed.configureTestingModule({
    imports: [LegalComponent],
    providers: [provideRouter([]), { provide: ActivatedRoute, useValue: { snapshot: { data: { tipo } } } }],
  });
  const fixture = TestBed.createComponent(LegalComponent);
  fixture.detectChanges();
  return fixture;
}

function texto(tipo: 'privacidade' | 'termos'): string {
  const fixture = criar(tipo);
  return (fixture.nativeElement as HTMLElement).textContent ?? '';
}

describe('LegalComponent', () => {
  it('renderiza a política com o controlador e o canal de contato', () => {
    const conteudo = texto('privacidade');
    expect(conteudo).toContain('Política de Privacidade');
    expect(conteudo).toContain('Evox Sistemas Digitais LTDA');
    expect(conteudo).toContain('21.543.966/0001-45');
    expect(conteudo).toContain('contato@evox.net.br');
    expect(conteudo).toContain('15 dias');
  });

  it('renderiza os termos com aceitação e contato', () => {
    const conteudo = texto('termos');
    expect(conteudo).toContain('Termos de Uso');
    expect(conteudo).toContain('Aceitação');
    expect(conteudo).toContain('13 anos');
  });

  it('descreve os dados financeiros e a trilha de auditoria na política', () => {
    const conteudo = texto('privacidade');
    expect(conteudo).toContain('Dados financeiros (módulo Finanças)');
    expect(conteudo).toContain('Contas financeiras');
    expect(conteudo).toContain('Categorias financeiras');
    expect(conteudo).toContain('Lançamentos');
    expect(conteudo).toContain('Transferências e ajustes');
    expect(conteudo).toContain('Trilha de auditoria');
    expect(conteudo).toContain('valores antes e depois');
    expect(conteudo).toContain('endereço IP e user-agent');
  });

  it('declara finalidades e bases legais do tratamento financeiro', () => {
    const conteudo = texto('privacidade');
    expect(conteudo).toContain('calcular saldos e resumos no servidor');
    expect(conteudo).toContain('Execução de contrato');
    expect(conteudo).toContain('Legítimo interesse');
  });

  it('identifica o operador do backup, a cifra e a transferência internacional', () => {
    const conteudo = texto('privacidade');
    expect(conteudo).toContain('Backblaze B2');
    expect(conteudo).toContain('operador da cópia de segurança externa');
    expect(conteudo).toContain('criptografado');
    expect(conteudo).toContain('chave privada');
    expect(conteudo).toContain('transferência internacional');
    expect(conteudo).not.toContain('sem transferência internacional');
    expect(conteudo).not.toContain('armazenados e processados no Brasil, sem transferência internacional');
  });

  it('declara a retenção, a exclusão não imediata e a exportação', () => {
    const conteudo = texto('privacidade');
    expect(conteudo).toContain('6 meses');
    expect(conteudo).toContain('14 dias');
    expect(conteudo).toContain('30 dias');
    expect(conteudo).toContain('A exclusão nas cópias não é imediata');
    expect(conteudo).toContain('as exclusões feitas depois dela são reaplicadas');
    expect(conteudo).toContain('espaço financeiro');
    expect(conteudo).toContain('exportação estruturada dos dados financeiros');
  });

  it('delimita o módulo Finanças nos termos', () => {
    const conteudo = texto('termos');
    expect(conteudo).toContain('Módulo Finanças');
    expect(conteudo).toContain('não é instituição financeira');
    expect(conteudo).toContain('não se conecta a bancos');
    expect(conteudo).toContain('não realiza pagamentos');
    expect(conteudo).toContain('não usa Open Finance');
    expect(conteudo).toContain('responsável pela exatidão dos valores');
  });
});
