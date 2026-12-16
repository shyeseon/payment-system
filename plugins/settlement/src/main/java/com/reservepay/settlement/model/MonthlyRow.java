package com.reservepay.settlement.model;

public record MonthlyRow(Long restaurantId, String entryType, Long grossSum, Long feeSum, Long netSum,
                         Long entryCount) {}
