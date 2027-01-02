# 0009. 출금과 이체를 1회 1억원으로 제한

- 상태: 확정
- 날짜: 2027-01-02

## 배경
시중 은행은 고객별로 1일 한도와 1회 한도가 다르다. ledger는 고객별 한도를 어떻게 정할지 아직 결정하지 않았다.

## 결정
- 출금과 이체 금액은 1회에 1원 이상 1억원 이하로 제한한다. 모든 고객에게 똑같이 적용한다.
- 입금에는 이 한도를 적용하지 않는다.
- 요청 DTO의 `amount`를 Spring Validation으로 검증한다. 범위를 벗어나면 400으로 응답하고, 메시지에 허용 범위와 요청한 금액을 넣는다.
- `Account.withdraw`에서도 USER 계좌의 출금 금액이 1억원을 넘으면 거절한다.
- 입금과 출금이 함께 쓰던 `AmountRequest`를 없애고 `DepositRequest`와 `WithdrawRequest`로 나눈다.

## 이유
비정상적인 출금과 이체를 막기 위해 1회 금액을 제한한다. 고객별 한도를 정하는 기준이 없으므로 모든 고객에게 같은 한도를 적용한다.

## 결과
- 한도를 넘는 출금과 이체는 서비스까지 가지 않고 거절된다. `AccountControllerTest`와 `TransferControllerTest`가 확인한다.
- `AccountService`와 `TransferService`를 직접 호출해도 `Account.withdraw`가 한도를 적용한다. `AccountTest`가 확인한다.
- 입금할 때도 SYSTEM 계좌의 `withdraw`를 호출하므로 SYSTEM 계좌에는 한도를 적용하지 않는다.
- 1일 한도는 없다. 여러 번 나누어 요청하면 합계가 1억원을 넘을 수 있다.
