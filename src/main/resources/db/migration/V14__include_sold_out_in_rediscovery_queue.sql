-- 재발견 대상에 품절(SOLD_OUT) 상품을 포함한다. 원본 삭제·접근 불가(REMOVED)만 제외한다.
-- 부분 조건은 RediscoveryQueryRepository.CANDIDATE_STATE_CONDITION과 같아야 한다.
DROP INDEX ziper.idx_product_cards_rediscovery_queue;

CREATE INDEX idx_product_cards_rediscovery_queue
    ON ziper.product_cards (user_id, next_rediscovery_at, id)
    WHERE is_deleted = FALSE AND status = 'PLANNED' AND link_status <> 'REMOVED';
