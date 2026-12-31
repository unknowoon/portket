-- 신규 진단만 보존한다. 과거 제안을 현재 목표로 소급 해석하지 않는다.
ALTER TABLE rebalance_proposals
    ADD COLUMN component_items jsonb,
    ADD COLUMN trade_plan_available boolean,
    ADD COLUMN trade_plan_unavailable_reason varchar(500);
