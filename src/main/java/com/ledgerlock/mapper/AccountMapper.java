package com.ledgerlock.mapper;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.dto.response.AccountResponse;
import org.springframework.stereotype.Component;

@Component
public class AccountMapper {

    public AccountResponse toResponse(Account account) {
        return new AccountResponse(
                account.getId(),
                account.getOwnerId(),
                account.getName(),
                account.getType(),
                account.getCurrency(),
                account.getCachedBalance(),
                account.isAllowOverdraft(),
                account.getStatus(),
                account.getCreatedAt()
        );
    }
}
