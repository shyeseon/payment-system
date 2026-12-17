package com.reservepay.settlement.dto;

import com.reservepay.settlement.model.Ledger;
import com.reservepay.settlement.model.Statement;
import java.time.LocalDate;
import java.util.List;

public record StatementResponse(String number, Long payoutId, String restaurantName, LocalDate payoutDate,
                                long grossTotal, long feeTotal, long payoutAmount, List<Line> lines) {

    public record Line(Long orderId, String entryType, LocalDate eventDate, Long gross, Long fee, Long net) {

        static Line from(Ledger l) {
            return new Line(l.orderId(), l.entryType(), l.eventDate(), l.grossAmount(), l.feeAmount(), l.netAmount());
        }
    }

    public static StatementResponse from(Statement s) {
        return new StatementResponse(s.number(), s.payout().id(), s.restaurantName(), s.payout().payoutDate(),
                s.grossTotal(), s.feeTotal(), s.payout().amount(), s.ledgers().stream().map(Line::from).toList());
    }
}
