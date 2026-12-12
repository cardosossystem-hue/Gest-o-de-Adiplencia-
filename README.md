# APIPAX — Gestão de Adimplência

Sistema SaaS multiempresa para gestão de clientes, contratos, mensalidades, cobrança e serviços funerários.

## Estado atual

Este repositório inicia a base versionada do APIPAX. `index.html` é uma demonstração navegável e responsiva, com dados locais no navegador. **Não é ainda a aplicação de produção**: autenticação, autorização, persistência multiusuário, pagamentos e integrações reais precisam ser implementados e testados antes do uso operacional.

## Abrir a demonstração

1. Baixe/cl que o repositório ou extraia o pacote de demonstração.
2. Abra `index.html` em um navegador moderno.
3. Login local demonstrativo: `admin` / `apipax123`.

Os dados de teste ficam no `localStorage` do navegador. Não use dados pessoais reais nesta demonstração.

## Supabase

Projeto Supabase associado: `https://jwlphtedjgdrdtdbclxo.supabase.co` (região `sa-east-1`). A referência do projeto está em `.env.example`.

A tela de login usa Supabase Auth com `signInWithPassword`, por meio da chave Publishable pública configurada em `supabase-config.js`. Essa chave pode ser exposta no navegador; nenhuma chave `secret` ou `service_role` pode ser incluída no frontend. Para uma futura migração Vite, use `VITE_SUPABASE_URL` e `VITE_SUPABASE_PUBLISHABLE_KEY` em arquivo `.env.local` não versionado.

O banco conectado foi inspecionado em 12/12/2026: projeto ativo/saudável. As migrações `core_multitenant` e `security_indexes_and_status` foram aplicadas e verificadas no projeto Supabase `Gestão de Adiplencia` (`jwlphtedjgdrdtdbclxo`). O schema público contém 9 tabelas com RLS habilitado e 22 políticas. A função preexistente `public.rls_auto_enable()` teve execução revogada para `anon` e `authenticated`; os advisors de segurança retornaram sem alertas. Ainda não existem organizações, usuários ou dados de negócio cadastrados. O login e as telas ainda precisam ser conectados ao Supabase Auth/Data API antes de uso real.

## Organização do projeto

- `index.html` — protótipo local para avaliação visual/funcional.
- `docs/REQUISITOS-APIPAX.md` — registro consolidado das regras e solicitações do produto.
- `supabase/migrations/` — migrações SQL versionadas; revisar e testar antes de aplicar.
- `.env.example` — nomes das variáveis necessárias, sem segredos.

## Princípios obrigatórios

- Isolamento por empresa (`organization_id`) no banco, com RLS; filtros apenas no frontend não são segurança.
- Autenticação real com Supabase Auth e autorização por associação/role, nunca por `user_metadata` editável.
- Auditoria de alterações financeiras, descontos, bonificações, cancelamentos, reativações e operações de estoque.
- Preservar histórico de contratos e valores; cancelamento não apaga contrato.
- Não expor chaves secretas no navegador.
- Backup, testes automatizados e revisão de segurança antes de produção.

## Fluxo de contribuição

Trabalhar em branches, revisar diff e testar migrações em ambiente de desenvolvimento antes de qualquer alteração no projeto de produção.
