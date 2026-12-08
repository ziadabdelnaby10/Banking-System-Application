package org.bank.transaction.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.bank.common.dto.request.CashDepositRequest;
import org.bank.common.dto.request.CashWithdrawalRequest;
import org.bank.common.dto.request.InternalTransferRequest;
import org.bank.common.dto.request.TransactionDecisionRequest;
import org.bank.common.dto.response.PageResponse;
import org.bank.common.dto.response.TransactionResponse;
import org.bank.common.dto.response.TransactionStatusHistoryResponse;
import org.bank.common.dto.response.TransactionSummaryResponse;
import org.bank.transaction.config.OpenApiConfig;
import org.bank.transaction.repository.TransactionSearchCriteria;
import org.bank.common.dto.dto.TransactionOutcome;
import org.bank.transaction.service.TransactionService;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/transactions")
@Tag(name = "Transactions", description = "Transfers, cash deposits and withdrawals, reversals and maker-checker approval. "
        + "Requires a bearer token; the permission needed is listed per operation. Every create call needs an "
        + "Idempotency-Key header.")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class TransactionController {

    private static final String KEY_PATTERN = "[A-Za-z0-9._:~-]{8,128}";
    private static final String KEY_MESSAGE = "must be 8-128 characters: letters, digits, '.', '_', ':', '~' or '-'";
    private static final String KEY_DOC = "Client-chosen unique key (e.g. a UUID). Repeating a call with the same key and "
            + "body returns the original transaction (200); the same key with a different body is a 409.";

    private static final Set<String> SORTABLE = Set.of("createdAt", "amount", "status", "txnRef");
    // Matches transactions_branch_created_idx / transactions_status_created_idx (newest first, no sort step).
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final TransactionService service;

    @PostMapping("/transfers")
    @Operation(summary = "Transfer between two accounts",
            description = "Permission: TRANSACTION_CREATE. Both accounts must be ACTIVE and in the given currency. Below the "
                    + "approval threshold the transfer is posted immediately (status POSTED, or FAILED with a reason when the "
                    + "Ledger refuses, e.g. insufficient funds); otherwise it is PENDING_APPROVAL until a checker decides. "
                    + "201 with a Location header when created, 200 when an identical request is replayed.")
    @PreAuthorize("hasAuthority('TRANSACTION_CREATE')")
    public ResponseEntity<TransactionResponse> transfer(
            @Parameter(description = KEY_DOC) @RequestHeader("Idempotency-Key") @NotBlank @Pattern(regexp = KEY_PATTERN, message = KEY_MESSAGE) String idempotencyKey,
            @Valid @RequestBody InternalTransferRequest request) {
        return respond(service.transfer(idempotencyKey, request));
    }

    @PostMapping("/deposits")
    @Operation(summary = "Cash deposit",
            description = "Permission: TRANSACTION_CREATE. Credits the account from the bank cash account. Same approval and "
                    + "idempotency behaviour as a transfer.")
    @PreAuthorize("hasAuthority('TRANSACTION_CREATE')")
    public ResponseEntity<TransactionResponse> deposit(
            @Parameter(description = KEY_DOC) @RequestHeader("Idempotency-Key") @NotBlank @Pattern(regexp = KEY_PATTERN, message = KEY_MESSAGE) String idempotencyKey,
            @Valid @RequestBody CashDepositRequest request) {
        return respond(service.deposit(idempotencyKey, request));
    }

    @PostMapping("/withdrawals")
    @Operation(summary = "Cash withdrawal",
            description = "Permission: TRANSACTION_CREATE. Debits the account to the bank cash account; the account cannot be "
                    + "overdrawn. Subject to the per-transaction and daily limits. Same approval and idempotency behaviour "
                    + "as a transfer.")
    @PreAuthorize("hasAuthority('TRANSACTION_CREATE')")
    public ResponseEntity<TransactionResponse> withdraw(
            @Parameter(description = KEY_DOC) @RequestHeader("Idempotency-Key") @NotBlank @Pattern(regexp = KEY_PATTERN, message = KEY_MESSAGE) String idempotencyKey,
            @Valid @RequestBody CashWithdrawalRequest request) {
        return respond(service.withdraw(idempotencyKey, request));
    }

    @PostMapping("/{id}/reverse")
    @Operation(summary = "Request the reversal of a posted transaction",
            description = "Permission: TRANSACTION_CREATE. Creates a REVERSAL transaction with the opposite movement. Only POSTED "
                    + "transactions that are not already reversed can be reversed. A reversal always needs a checker.")
    @PreAuthorize("hasAuthority('TRANSACTION_CREATE')")
    public ResponseEntity<TransactionResponse> reverse(
            @PathVariable UUID id,
            @Parameter(description = KEY_DOC) @RequestHeader("Idempotency-Key") @NotBlank @Pattern(regexp = KEY_PATTERN, message = KEY_MESSAGE) String idempotencyKey,
            @Valid @RequestBody TransactionDecisionRequest request) {
        return respond(service.reverse(idempotencyKey, id, request));
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approve a pending transaction",
            description = "Permission: TRANSACTION_APPROVE. The checker must be a different user than the maker. The "
                    + "transaction is posted to the Ledger straight away; the response shows POSTED or FAILED.")
    @PreAuthorize("hasAuthority('TRANSACTION_APPROVE')")
    public TransactionResponse approve(@PathVariable UUID id, @Valid @RequestBody TransactionDecisionRequest request) {
        return service.approve(id, request);
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Reject a pending transaction",
            description = "Permission: TRANSACTION_APPROVE. The checker must be a different user than the maker. REJECTED is final.")
    @PreAuthorize("hasAuthority('TRANSACTION_APPROVE')")
    public TransactionResponse reject(@PathVariable UUID id, @Valid @RequestBody TransactionDecisionRequest request) {
        return service.reject(id, request);
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Retry posting a failed transaction",
            description = "Permission: TRANSACTION_RETRY. Only FAILED (or stuck APPROVED) transactions. Safe to repeat: the "
                    + "Ledger never posts the same transaction reference twice.")
    @PreAuthorize("hasAuthority('TRANSACTION_RETRY')")
    public TransactionResponse retry(@PathVariable UUID id) {
        return service.retry(id);
    }

    @GetMapping
    @Operation(summary = "Search transactions",
            description = "Permission: TRANSACTION_VIEW. Restricted to the caller's branch unless the caller has a branch-bypass "
                    + "role. Filter status=PENDING_APPROVAL for the checker inbox. Newest first; page size is capped at 100. "
                    + "Sortable fields: createdAt, amount, status, txnRef.")
    @PreAuthorize("hasAuthority('TRANSACTION_VIEW')")
    public PageResponse<TransactionSummaryResponse> search(@ParameterObject @Valid TransactionSearchCriteria criteria,
                                                           @ParameterObject Pageable pageable) {
        return service.search(criteria, SafePageable.restrict(pageable, SORTABLE, DEFAULT_SORT));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a transaction", description = "Permission: TRANSACTION_VIEW. 404 outside the caller's branch.")
    @PreAuthorize("hasAuthority('TRANSACTION_VIEW')")
    public TransactionResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "Get the status history of a transaction",
            description = "Permission: TRANSACTION_VIEW. Every status change with who made it and why, oldest first.")
    @PreAuthorize("hasAuthority('TRANSACTION_VIEW')")
    public List<TransactionStatusHistoryResponse> history(@PathVariable UUID id) {
        return service.history(id);
    }

    private static ResponseEntity<TransactionResponse> respond(TransactionOutcome outcome) {
        if (!outcome.created()) {
            return ResponseEntity.ok(outcome.transaction());
        }
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/transactions/{id}").buildAndExpand(outcome.transaction().id()).toUri();
        return ResponseEntity.created(location).body(outcome.transaction());
    }
}
