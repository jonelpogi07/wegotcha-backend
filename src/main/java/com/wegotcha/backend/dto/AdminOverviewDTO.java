package com.wegotcha.backend.dto;

import com.wegotcha.backend.domain.ApplicationStatus;
import com.wegotcha.backend.domain.StayStatus;
import lombok.*;

import java.util.List;
import java.util.Map;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AdminOverviewDTO {
    // User counts
    private Long totalUsers;
    private Long activeUsers;
    private Long suspendedUsers;

    // Role-based counts
    private Long totalClients;
    private Long totalGigsters;

    // Gig counts by status
    private Long totalGigs;
    private Long openGigs;
    private Long inProgressGigs;
    private Long completedGigs;
    private Long cancelledGigs;
    private Long merchantGigs;
    private Long serviceGigs;
    private Long totalMerchants;
    private Long activeMerchants;
    private Long openMerchants;
    private Long pendingMerchants;
    private Long totalServiceProviders;
    private Long activeServiceProviders;
    private Long verifiedServiceProviders;
    private Long pendingServiceProviders;
    private Long urgentGigsToday;

    private Long totalProperties;
    private Long activeProperties;
    private Long pendingProperties;
    private Map<StayStatus, Long> staysByStatus;
    /** Gig Coins charged to owners when stays completed. */
    private Long stayGigCoinsEarned;

    // Application counts
    private Long totalApplications;
    private Map<ApplicationStatus, Long> applicationsByStatus;

    // Financial
    private Long totalGigCoinsInCirculation;
    private Double totalCompletedGigValuePhp;

    // Disputes
    private Long openReportsCount;
    private Long pendingAppealsCount;
    /** What waits for an admin: gig and chat disputes, complaints about people or listings, and store orders. */
    private Long pendingDisputes;
    private Long pendingComplaints;
    private Long ordersToCheck;
    private Long staysToCheck;
    private Long gigsToCheck;
    private Long pendingIdChecks;
    private Long pendingPhoneChecks;
    private Long pendingTopups;
    private Long openHelpRequests;
    private Long pendingRiders;
    private Long crashReports;

    // Geography
    private List<BarangayStatsDTO> topBarangays;
}