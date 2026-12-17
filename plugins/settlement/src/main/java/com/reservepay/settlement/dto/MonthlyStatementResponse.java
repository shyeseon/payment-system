package com.reservepay.settlement.dto;

import com.reservepay.settlement.model.Ledger;
import com.reservepay.settlement.model.MonthlyRow;
import com.reservepay.settlement.model.MonthlyStatement;
import java.time.LocalDate;
import java.util.List;

/** netTotal = paidAmount + pendingAmount + heldAmount */
public record MonthlyStatementResponse(String month, Long restaurantId, String restaurantName, long grossTotal,
                                       long feeTotal, long netTotal, long paidAmount, long pendingAmount,
                                       long heldAmount, List<Summary> summary, List<Line> lines) {

    public record Summary(String entryType, long count, long gross, long fee, long net) {

        static Summary from(MonthlyRow row) {
            return new Summary(row.entryType(), row.entryCount(), row.grossSum(), row.feeSum(), row.netSum());
        }
    }

    /** payoutId: 지급이 끝난 건의 지급별 정산서로 이어진다. 아직이면 null */
    public record Line(Long orderId, String entryType, LocalDate eventDate, long gross, long fee, long net,
                       String status, LocalDate dueDate, Long payoutId) {

        static Line from(Ledger l) {
            return new Line(l.orderId(), l.entryType(), l.eventDate(), l.grossAmount(), l.feeAmount(), l.netAmount(),
                    l.status(), l.dueDate(), l.payoutId());
        }
    }

    public static MonthlyStatementResponse from(MonthlyStatement s) {
        MonthlyRow total = s.total();
        return new MonthlyStatementResponse(s.month().toString(), s.restaurantId(), s.restaurantName(),
                total.grossSum(), total.feeSum(), total.netSum(), s.netOf("PAID"), s.netOf("PENDING"), s.netOf("HOLD"),
                s.byType().stream().map(Summary::from).toList(), s.ledgers().stream().map(Line::from).toList());
    }
}
