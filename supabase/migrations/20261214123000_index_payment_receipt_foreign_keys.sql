create index if not exists payment_receipts_contract_id_idx on public.payment_receipts(contract_id);
create index if not exists payment_receipts_customer_id_idx on public.payment_receipts(customer_id);
create index if not exists payment_receipts_received_by_idx on public.payment_receipts(received_by);
create index if not exists payments_receipt_id_idx on public.payments(receipt_id);