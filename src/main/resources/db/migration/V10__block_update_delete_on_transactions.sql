-- 원장 기록은 저장한 뒤 수정하거나 삭제할 수 없다. 애플리케이션과 직접 실행한 SQL을 모두 DB가 거절한다.
-- 행을 변경하기 직전에 SQL 문을 실패시킨다(오류 코드 1644, SQLSTATE 45000). insert는 막지 않는다.
--
-- 로컬과 테스트의 MySQL은 바이너리 로그를 끄므로 ledger 계정의 권한으로 트리거를 만들 수 있다.
-- 바이너리 로그가 켜진 MySQL에서는 SUPER 권한이 없으면 오류 1419로 실패한다.
create trigger trg_transactions_block_update
    before update on transactions
    for each row
    signal sqlstate '45000'
        set message_text = '원장 기록은 수정할 수 없습니다';

create trigger trg_transactions_block_delete
    before delete on transactions
    for each row
    signal sqlstate '45000'
        set message_text = '원장 기록은 삭제할 수 없습니다';
