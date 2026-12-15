# Segurança do Erpocket

O código é público (MIT) para auditoria. Segredos nunca ficam no repositório:
senhas, `service_role`, tokens de marketplace e chaves privadas vivem só no
servidor (Supabase) ou no aparelho do dono. A chave *publishable* do Supabase
e o WhatsApp de contato são públicos por desenho — quem protege os dados é
login + RLS no banco.

Achou uma falha? Fale direto com o mantenedor pelo WhatsApp/e-mail do README,
sem abrir issue pública com detalhes exploráveis. Não acesse dados de outros
usuários ao testar.
