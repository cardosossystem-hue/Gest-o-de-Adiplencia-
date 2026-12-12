# APIPAX — Requisitos consolidados do produto

Este documento preserva as solicitações funcionais já definidas para orientar a implementação. Quando uma regra estiver explicitamente condicionada a decisão futura, não presumir detalhes adicionais.

## 1. SaaS multiempresa e acesso

- O APIPAX é alugado por várias empresas, com isolamento rigoroso dos dados de cada organização.
- Um moderador da plataforma convida o representante da empresa por link. O representante aceita, define senha e completa o cadastro empresarial (CNPJ, razão social, nome fantasia, endereço e contatos).
- A marca APIPAX permanece fixa; o nome fantasia da empresa ativa aparece junto à marca.
- O administrador da empresa cadastra/convida seus próprios funcionários e concede somente as permissões autorizadas.
- O painel/tela de login é o mesmo para todos os usuários; os módulos e operações disponíveis dependem das permissões.
- O logotipo APIPAX é um atalho discreto: ao clicar, retorna ao início/Dashboard e atualiza a tela.
- Deve existir botão Sair.
- Rodapé discreto: “Desenvolvido por CardososSystem” e “Suporte (91) 9 8603-0228”, sem ação nos textos. Ícone Instagram abre `https://www.instagram.com/cardosossystem?evlk=MWpwaDA1dnJhcmNpag==`.
- Ícone flutuante discreto de WhatsApp abre `https://wa.me/5591986030228` com mensagem personalizada que identifica a empresa cadastrada.
- Interface responsiva para computador, tablet e celular; menus e controles têm realce ao passar o mouse/foco.
- Todos os módulos devem permitir adicionar, editar e excluir conforme permissões, mantendo trilha de auditoria quando houver impacto histórico/financeiro. Exclusão de contratos e transações históricas deve ser lógica/segura, não apagamento que destrua histórico.

## 2. Clientes e dependentes

- Cadastro obrigatório: nome, CPF, RG, contato, endereço, nascimento, número, bairro, cidade, CEP e plano. Demais campos opcionais.
- Campos complementares: complemento, e-mail, contato alternativo, observações, vendedor responsável, taxa de adesão, data do contrato, data da primeira mensalidade/vencimento, forma de pagamento e confirmação de pagamento da primeira mensalidade.
- Antes do botão principal de salvar no formulário, há botão “Dependentes” para cadastrar dependentes vinculados ao titular.
- Planos e limites: Ouro — titular + até 15 dependentes, R$ 65/mês; Prata — titular + até 10 dependentes, R$ 50/mês; Bronze — titular + até 5 dependentes, R$ 40/mês.
- Dependentes têm registros individuais e grau de parentesco (cônjuge, filho(a), pai, mãe, irmão(ã), avós, netos, outro).
- CPF normalizado é identificador de prevenção de duplicidade, único dentro da empresa. Se CPF estiver ausente, sinalizar possível duplicidade para revisão manual; não mesclar apenas por nome.
- Cada cliente recebe número de contrato sequencial, iniciando em `01`, depois `02`, `03` e assim sucessivamente, sem reutilizar números já emitidos.
- Forma de pagamento: escritório, carnê/Pix ou cobrador. Se a primeira mensalidade foi paga, registrar baixa e forma de pagamento; se não, criar parcela pendente conforme vencimento informado.
- Carnê anual com 12 parcelas mensais, normalmente a partir do mês seguinte ao cadastro, respeitando a data explícita de primeiro vencimento informada no contrato.

## 3. Situação e ciclo de vida do contrato

- Novo contrato permanece “Em carência” até cumprir simultaneamente: (a) 90 dias contados da primeira mensalidade efetivamente paga; e (b) pagamento das três primeiras mensalidades.
- Pagar três mensalidades antes de completar os 90 dias não encerra a carência. A baixa das parcelas deve ser registrada normalmente.
- Se a segunda mensalidade for paga com atraso de três meses, o cliente continua em carência até quitar a terceira mensalidade e cumprir também os 90 dias.
- Ao cumprir ambas as condições, situação passa automaticamente para “Ativo (Em dia)” / “Em dias”.
- Com três mensalidades em atraso, o contrato passa para “Suspenso”. A suspensão só é removida mediante pagamento/regularização ou negociação registrada.
- Cancelamento é manual, quando o escritório não tem retorno do cliente. Contrato cancelado permanece salvo e pode ser reativado sem criar novo contrato; permite reiniciar adesão/ciclo, alterar data de adesão, vencimento e plano, preservando histórico anterior.
- Menu de contratos/clientes com filtros: Todos/Clientes, Em dia, Suspenso, Em carência e Cancelados.
- Não confundir cancelamento com suspensão. Reativação não apaga histórico.

## 4. Benefício funerário durante carência/suspensão

- Novo contrato: carência de 90 dias contados da primeira mensalidade paga, condicionada também à quitação das três primeiras mensalidades para tornar-se ativo.
- Se houver óbito durante a carência, como o cliente já aderiu e pagou a taxa de adesão, pode haver desconto de até 50% no funeral.
- Com três mensalidades em atraso, contrato suspenso; se titular ou dependente falecer, poderá haver desconto no funeral de 5% a 50%, conforme regra/decisão autorizada pelo escritório.
- Percentuais concedidos devem ser auditados (responsável, motivo, data, valor original, desconto e valor final). Não alterar a dívida original.

## 5. Financeiro, carnê e caixa

- Frente de caixa simples: tela inicial contém busca por nome, CPF, número do contrato, telefone e situação; não exibir catálogo de produtos por padrão.
- Selecionado o cliente, mostrar plano, contrato, saldo e parcelas pagas/pendentes/atrasadas. Permitir selecionar várias parcelas e receber em dinheiro, Pix, débito/crédito ou outro.
- Em dinheiro, informar valor recebido e calcular troco.
- Fluxos separados: (1) pagamento de parcelas/contrato; (2) venda particular de produto/serviço. Catálogo aparece somente ao iniciar venda particular.
- Bonificação de mensalidades exige permissão, justificativa e auditoria, mantendo histórico financeiro.
- Desconto para quitação de inadimplência selecionável de 5% a 50%, com cálculo automático e registro de dívida original, desconto e liquidação; exige autorização e auditoria.
- Carnê padronizado para impressão: capa, contracapa e parcelas com dimensões iguais; cada parcela tem canhoto destacável. Incluir marca APIPAX e empresa, cliente/CPF, contrato, plano, número da parcela, valor, vencimento e QR Pix.
- QR Pix deve usar chave cadastrada da empresa e referência/valor da parcela. QR gerado não é confirmação de pagamento; baixa exige confirmação/conciliation.
- Reajustes anuais preservam valores históricos, registrando preço anterior/novo, data de vigência e política de aplicação.

## 6. Serviço funerário e ordem de serviço

- OS registra falecido, CPF/RG se disponível, data/hora do óbito, local (hospital, casa, clínica ou outro), instituição, endereço/cidade, cemitério, cidade/endereço, data/hora do sepultamento, funcionário responsável, titular do plano, situação, observações e documentos.
- Opção de velório sim/não; se sim, local, endereço/cidade e início/fim.
- Cadastro de cemitérios (nome, cidade, endereço e contato), histórico de serviços e OS imprimível.
- Plano define itens/procedimentos cobertos. Para associado elegível e em dia, registrar consumo coberto sem cobrança. Cliente particular paga preço de catálogo. Extras fora da cobertura podem ser cobrados de associados.
- Separar custo do item, preço de venda e valor coberto para contabilidade.

## 7. Estoque e catálogo

- Catálogo: urnas/modelos, flores, coroas, véus, roupas, velas, paramentação, formol, kit café, translado e remoções.
- Localidades de translado inicialmente: Belém, Castanhal e Santa Isabel.
- Produtos têm descrição, modelo, quantidade, custo, preço, foto quando útil e movimentações.
- Consumo e movimentos de estoque devem estar vinculados à OS. Diferenciar estoque/custo, preço particular e cobertura do plano.

## 8. Coletores e GPS

- Painel de GPS mostra localização do cobrador, rota em horário de trabalho, identidade, início/fim, clientes visitados, histórico e produtividade.
- Implementar com transparência, aviso, permissão e finalidade limitada ao expediente; não rastrear fora do horário de trabalho.
- Aplicativo do cobrador deve identificar empresa e cobrador autenticado, exibindo somente clientes/operações atribuídos/autorizados. Detalhes adicionais aguardam especificação do usuário.
- Fila offline deve manter escopo de empresa e usuário.

## 9. Dashboard e relatórios

- Painel profissional, moderno, intuitivo e responsivo, com indicadores calculados de contratos/parcelas/pagamentos reais: adimplência, inadimplência, clientes ativos, contratos, valores previstos/recebidos/em aberto, parcelas vencidas, desempenho de cobradores/vendedores e tendências mensais.
- Não usar números fictícios em produção. Protótipos devem identificar dados demonstrativos.
- Relatórios e recibos padronizados, com dados dinâmicos da empresa.

## 10. Segurança, auditoria e integridade

- Todas as tabelas de negócio devem ter `organization_id` obrigatório e RLS no PostgreSQL; autorização no backend, não somente filtros de interface.
- Separar papel de moderador da plataforma dos papéis internos da empresa.
- Registrar auditoria para alterações financeiras, permissões, descontos, bonificações, pagamentos, cancelamentos/reativações, OS e estoque.
- Nenhuma empresa pode consultar dados de outra. Usuário só acessa módulos/ações autorizados.
- Segredos Supabase nunca entram no frontend ou no Git. Usar chave publicável/anon com RLS e Auth; nunca expor service role.

## 11. Identidade e suporte

- Nome/brand APIPAX fixo; identificação da empresa ativa visível.
- Rodapé inferior discreto e sem chamar atenção excessiva.
- Link do Instagram CardososSystem e WhatsApp com mensagem dinâmica identificando a empresa.
- Tela única de login para todos os perfis, com autorização individual após autenticação.
