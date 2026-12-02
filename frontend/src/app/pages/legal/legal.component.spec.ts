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
  return ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ').trim();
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
    expect(conteudo).toContain('campos do registro antes e depois');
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
    expect(conteudo).toContain('quando o backup externo estiver ativado');
    expect(conteudo).toContain('operador da cópia de segurança externa');
    expect(conteudo).toContain('criptografado');
    expect(conteudo).toContain('não é enviado em claro');
    expect(conteudo).toContain('chave privada');
    expect(conteudo).toContain('fora do Brasil');
    expect(conteudo).toContain('transferência internacional');
    expect(conteudo).not.toContain('sem transferência internacional');
    expect(conteudo).not.toContain('armazenados e processados no Brasil, sem transferência internacional');
  });

  it('declara a retenção fiel ao que o sistema faz hoje', () => {
    const conteudo = texto('privacidade');
    expect(conteudo).toContain('6 meses');
    expect(conteudo).toContain('14 dias');
    expect(conteudo).toContain('até 30 dias');
    expect(conteudo).toContain('conforme o ciclo de vida configurado');
    expect(conteudo).toContain('A exclusão nas cópias não é imediata');
    expect(conteudo).toContain('as exclusões feitas depois dela são reaplicadas');
    expect(conteudo).toContain('espaço financeiro');
    expect(conteudo).toContain('exportação estruturada dos dados financeiros');
    expect(conteudo).toContain('Tentativas de login');
    expect(conteudo).toContain('tentativas associadas ao e-mail da conta são removidas');
    expect(conteudo).toContain('Auditoria administrativa');
    expect(conteudo).toContain('autoria (identificador e e-mail) é anonimizada');
    expect(conteudo).toContain('Sessões: válidas até expirarem ou serem revogadas');
    expect(conteudo).not.toContain('Tentativas de login e registros de segurança do acesso');
    expect(conteudo).not.toContain('registros de segurança do acesso: 6 meses');
  });

  it('declara o armazenamento local, o token e o risco de XSS', () => {
    const conteudo = texto('privacidade');
    expect(conteudo).toContain('Armazenamento local');
    expect(conteudo).toContain('token de sessão');
    expect(conteudo).toContain('nome e e-mail do perfil');
    expect(conteudo).toContain('até o logout/expiração');
    expect(conteudo).toContain('proteção contra XSS');
    expect(conteudo).toContain('cada conta acessa apenas os próprios dados e o próprio espaço financeiro');
    expect(conteudo).toContain('HTTPS/TLS entre o app ou o navegador e a API');
  });

  it('explica a exclusão assistida com verificação e prazo', () => {
    const conteudo = texto('privacidade');
    expect(conteudo).toContain('verificação de identidade');
    expect(conteudo).toContain('e-mail cadastrado');
    expect(conteudo).toContain('prazo de até');
    expect(conteudo).toContain('15 dias');
    expect(conteudo).toContain('ficam registrados');
    expect(conteudo).toContain('mudanças relevantes serão comunicadas nesta página');
  });

  it('delimita o módulo Finanças nos termos', () => {
    const conteudo = texto('termos');
    expect(conteudo).toContain('Módulo Finanças');
    expect(conteudo).toContain('não é instituição financeira');
    expect(conteudo).toContain('não se conecta a bancos');
    expect(conteudo).toContain('não realiza pagamentos');
    expect(conteudo).toContain('não usa Open Finance');
    expect(conteudo).toContain('responsável pela exatidão dos valores');
    expect(conteudo).toContain('não inclua dados sensíveis');
    expect(conteudo).toContain('comunicadas nesta página');
  });
});
