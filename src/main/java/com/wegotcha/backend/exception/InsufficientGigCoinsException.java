package com.wegotcha.backend.exception;

public class InsufficientGigCoinsException extends RuntimeException {
    private final int currentBalance;
    private final int requiredAmount;

    public InsufficientGigCoinsException(int currentBalance, int requiredAmount) {
        super("Insufficient GigCoins: " + currentBalance + " available, " + requiredAmount + " required");
        this.currentBalance = currentBalance;
        this.requiredAmount = requiredAmount;
    }

    public int getCurrentBalance() { return currentBalance; }
    public int getRequiredAmount() { return requiredAmount; }
}
