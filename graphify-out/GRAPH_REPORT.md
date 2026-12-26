# Graph Report - wegotcha-backend  (2026-12-23)

## Corpus Check
- 431 files · ~100,745 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 7 file(s) not represented in the graph (top: (none) 4, .properties 2, .cmd 1)

## Summary
- 5088 nodes · 17935 edges · 187 communities (59 shown, 128 thin omitted)
- Extraction: 75% EXTRACTED · 25% INFERRED · 0% AMBIGUOUS · INFERRED: 4465 edges (avg confidence: 0.85)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `8252a453`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- MerchantOrderDTO
- .getId
- StayBookingDTO
- JobControllerTest
- list
- lombok.RequiredArgsConstructor
- MerchantOrderService
- StayLifecycleServiceTest
- Merchant
- JobPostDTO
- jakarta.servlet.http.HttpServletRequest
- SecurityConfig.java
- User
- GigcoinTopupRequest
- StayBooking
- MerchantOrder
- Report
- ServiceProvider
- OfferEntry
- MerchantOrderServiceTest
- PartnerRiderServiceTest
- ReportDTO
- SystemSettings
- PropertyController
- AdminOverviewDTO
- PropertyControllerTest
- JobCategory
- AdminCatalogPartnerDTO
- Property
- RiderOrderTimeoutServiceTest
- AdminController
- ApplicationController
- PasswordServiceTest
- UserDTO
- StayLifecycleService
- org.springframework.transaction.annotation.Transactional
- MerchantDTO
- AdminReportDTO
- .updateSettings
- ArrivalCodeServiceTest
- ContactInfoDTO
- UserBlock
- UserSummaryDTO
- StayStatus
- AiPolishService
- .createTargetReport
- .requireNonAdmin
- .createFromGigster
- .active
- org.junit.jupiter.api.Test
- GigCoinTransaction
- CurrentUser
- ApplicationStatus
- ServiceProviderDTO
- .requireValidPin
- StayBookingService
- .update
- .create
- .createFromService
- ServiceProviderController
- .getId
- PartnerRider
- PropertyDTO
- ReviewController
- NotificationMute
- list
- .register
- .updateMyLocation
- PartnerRiderDTO
- DevicePushToken
- RiderJobFeedServiceTest
- PartnerRiderService
- .searchNearbyGigsters
- JobStatus
- lombok.Getter
- PushServiceTest
- MerchantController
- .create
- RoomTypeDTO
- GigsterService
- MerchantProduct
- Notification
- .book
- AdminApplicationDTO
- MerchantOrderRepository
- StayController
- AppealRepository
- CreatePropertyRequest
- AdminStayDTO
- UpdateUserRequest
- PushCategory
- .findByIdForUpdate
- AppealDTO
- ServicePackage
- ChatNotificationServiceTest
- NearbyGigsterDTO
- lombok.RequiredArgsConstructor
- RoomType
- .update
- .endedAt
- lombok.Builder
- PropertyController
- BarangayStatsDTO
- .setUserStatus
- OrderFeedbackServiceTest
- JobControllerTest.java
- org.springframework.data.jpa.repository.Query
- ReviewDTO
- .create
- RoomBlock
- .now
- .place
- .create
- NearbyGigNotifierTest
- AdminGigDTO
- Review
- com.fasterxml.jackson.databind.ObjectMapper
- AdminPropertyControllerTest
- StayStatus
- MerchantControllerTest
- .delete
- .refused
- AdminCatalogItemDTO
- AdminAction
- PushSubscription
- CodPolicy
- OrderItem
- ExpoPushClient
- .createReport
- ServiceCategory
- DeleteAccountRequest
- MerchantOrderStatus
- AuthResponse
- PushController.java
- GigSourceType
- CreateAppealRequestTest
- .quote
- .acceptTerms
- KantoJobsApplication.java
- .update
- .searchOpenJobs
- AppealEvidence
- org.springframework.data.domain.Page
- AdminControllerTest
- ChatMessageDTO
- .adjustGigCoins
- ServicePackageDTO
- OrderRouteServiceTest
- org.junit.jupiter.api.Test
- .push
- NotificationRepository
- .updateGigsterService
- GigsterServiceDTO
- PatchMapping
- AdminUserDTO
- ChatPushListenerTest
- AppealEvidenceDTO
- GigcoinTopupServiceTest
- OfferStatus
- GigCoinLedgerService.java
- ChatControllerSendPushTest
- RateLimitFilterTest.java
- ChatClosure
- StayControllerTest
- ForgotPasswordRequest
- MessageType
- RoomBlockDTO
- StayCounterParty
- DriverReviewRequest
- .chargeCompletion
- .moderate
- .merchantOrders
- CreateAppealRequest
- com.wegotcha:wegotcha-backend
- ApplicationMapperTest.java

## God Nodes (most connected - your core abstractions)
1. `User` - 264 edges
2. `JobPost` - 141 edges
3. `MerchantOrder` - 114 edges
4. `MerchantOrderDTO` - 111 edges
5. `JobControllerTest` - 94 edges
6. `Application` - 89 edges
7. `CurrentUser` - 88 edges
8. `MerchantOrderServiceTest` - 83 edges
9. `AdminController` - 81 edges
10. `MerchantOrderService` - 80 edges

## Surprising Connections (you probably didn't know these)
- `wegotcha-backend` --references--> `DataSeeder`  [INFERRED]
  README.md → src/main/java/com/wegotcha/backend/seed/DataSeeder.java
- `ApplicationController` --references--> `ApplicationRepository`  [EXTRACTED]
  src/main/java/com/wegotcha/backend/controller/ApplicationController.java → src/main/java/com/wegotcha/backend/repository/ApplicationRepository.java
- `ApplicationController` --references--> `GigsterServiceRepository`  [EXTRACTED]
  src/main/java/com/wegotcha/backend/controller/ApplicationController.java → src/main/java/com/wegotcha/backend/repository/GigsterServiceRepository.java
- `ApplicationController` --references--> `JobPostRepository`  [EXTRACTED]
  src/main/java/com/wegotcha/backend/controller/ApplicationController.java → src/main/java/com/wegotcha/backend/repository/JobPostRepository.java
- `ApplicationController` --references--> `ReportRepository`  [EXTRACTED]
  src/main/java/com/wegotcha/backend/controller/ApplicationController.java → src/main/java/com/wegotcha/backend/repository/ReportRepository.java

## Import Cycles
- None detected.

## Communities (187 total, 128 thin omitted)

### Community 0 - "MerchantOrderDTO"
Cohesion: 0.03
Nodes (6): MerchantOrderController, DeclineMerchantOrderRequest, FlaggedRiderOrdersDTO, MerchantOrderDTO, RiderLocationDTO, SubmitPaymentRequest

### Community 2 - "StayBookingDTO"
Cohesion: 0.06
Nodes (4): StayBookingDTO, GuestSummary, PropertySummary, RoomSummary

### Community 4 - "list"
Cohesion: 0.07
Nodes (12): ManilaTime, ReportStatus, APPEALED, PENDING, REFUNDED, REJECTED, RESOLVED, ReportType (+4 more)

### Community 5 - "lombok.RequiredArgsConstructor"
Cohesion: 0.07
Nodes (7): GeoUtil, UploadUrl, Role, ADMIN, USER, ApplicationMapper, PropertyMapper

### Community 10 - "jakarta.servlet.http.HttpServletRequest"
Cohesion: 0.06
Nodes (3): GlobalExceptionHandler, RateLimitFilter, GlobalExceptionHandlerTest

### Community 11 - "SecurityConfig.java"
Cohesion: 0.08
Nodes (8): CloudinaryConfig, JacksonConfig, SecurityConfig, UploadController, CloudinaryService, UploadResult, SecurityConfigCorsTest, CloudinaryServiceTest

### Community 15 - "MerchantOrder"
Cohesion: 0.07
Nodes (4): MerchantOrder, OrderRouteDTO, Meeting, Target

### Community 16 - "Report"
Cohesion: 0.06
Nodes (4): Appeal, Report, ResolveReportRequest, AdminTargetReportTest

### Community 18 - "OfferEntry"
Cohesion: 0.12
Nodes (7): OfferEntry, Status, ACCEPTED, PENDING, REJECTED, SUPERSEDED, WITHDRAWN

### Community 28 - "JobCategory"
Cohesion: 0.14
Nodes (13): JobCategory, APPLIANCE_AIRCON, BEAUTY_GROOMING, CAREGIVING_PET, CLEANING, DIGITAL_ADMIN, ERRANDS_DELIVERY, EVENTS (+5 more)

### Community 33 - "ApplicationController"
Cohesion: 0.07
Nodes (7): ApplicationController, Negotiation, Party, APPLICANT, POSTER, ApplicationDTO, ApplicationAccessService

### Community 41 - "ArrivalCodeServiceTest"
Cohesion: 0.07
Nodes (8): ArrivalCode, Kind, DELIVERY, GIG, PICKUP, STAY, ArrivalCodeRepository, ArrivalCodeServiceTest

### Community 44 - "UserSummaryDTO"
Cohesion: 0.07
Nodes (6): GigsterRateType, both, hourly, per_gig, ApplicantDTO, UserSummaryDTO

### Community 45 - "StayStatus"
Cohesion: 0.11
Nodes (5): PaymentMethod, CASH, GCASH, MAYA, PropertyBookingDTO

### Community 46 - "AiPolishService"
Cohesion: 0.11
Nodes (7): AiPolishController, SettingsController, PolishGigRequest, PolishGigResponse, AiPolishService, AiPolishServiceTest, TestFixture

### Community 50 - ".active"
Cohesion: 0.15
Nodes (4): RiderJobController, RiderJobDTO, RiderSummaryDTO, RiderTotals

### Community 51 - "org.junit.jupiter.api.Test"
Cohesion: 0.09
Nodes (4): UploadUrlTest, PushCategoryTest, NotificationServiceTest, SystemSettingsServicePropertiesTest

### Community 52 - "GigCoinTransaction"
Cohesion: 0.07
Nodes (16): GigCoinTransaction, TransactionType, ADMIN_ADJUSTMENT, COMPLETION_DEDUCTION_GIGSTER_BOOKING, COMPLETION_DEDUCTION_MERCHANT, COMPLETION_DEDUCTION_SERVICE, COMPLETION_DEDUCTION_STAY, GCASH_TOPUP (+8 more)

### Community 53 - "CurrentUser"
Cohesion: 0.09
Nodes (12): CurrentUser, LegalConstants, BlockController, NotificationController, UserController, WalletController, UserMapper, GigCoinTransactionRepository (+4 more)

### Community 54 - "ApplicationStatus"
Cohesion: 0.16
Nodes (8): ApplicationStatus, ACCEPTED, CANCELLED, INVITED, OFFERED, PENDING, REJECTED, SCREENING

### Community 55 - "ServiceProviderDTO"
Cohesion: 0.07
Nodes (3): ServiceProviderDTO, ServiceProviderMapper, ServiceProviderMapperTest

### Community 56 - ".requireValidPin"
Cohesion: 0.14
Nodes (3): RoadDistance, GeoUtilTest, RoadDistanceServiceTest

### Community 57 - "StayBookingService"
Cohesion: 0.09
Nodes (6): PasswordController, StayMapper, RoomTypeRepository, PasswordService, StayAutoCompleteStep, StayBookingService

### Community 58 - ".update"
Cohesion: 0.10
Nodes (5): JobTiming, FLEXIBLE, SCHEDULED, URGENT, UpdateJobPostRequest

### Community 59 - ".create"
Cohesion: 0.11
Nodes (5): CompensationType, FIXED, HOURLY, CreateJobPostRequest, GigPostedEvent

### Community 62 - ".getId"
Cohesion: 0.04
Nodes (8): ChatController, ChatMessage, ChatThreadDTO, CreateChatReportRequest, ChatMessageRepository, ChatSnapshotBuilder, ChatControllerClosedTest, ChatSnapshotBuilderTest

### Community 63 - "PartnerRider"
Cohesion: 0.09
Nodes (3): PartnerRider, PartnerRiderRepository, RiderDispatchNotifierTest

### Community 64 - "PropertyDTO"
Cohesion: 0.08
Nodes (5): PropertyType, APARTMENT, HOTEL, RESORT, PropertyDTO

### Community 65 - "ReviewController"
Cohesion: 0.08
Nodes (9): ReviewController, WorkType, DIRECT_BOOKING, INVITE, MERCHANT_DELIVERY, MERCHANT_STORE, STANDARD, STAY (+1 more)

### Community 67 - "list"
Cohesion: 0.12
Nodes (3): RoomBlockRepository, SystemSettingsRepository, UserBlockRepository

### Community 68 - ".register"
Cohesion: 0.09
Nodes (4): LoginThrottle, LoginRequest, RegisterRequest, AuthControllerTest

### Community 70 - "PartnerRiderDTO"
Cohesion: 0.11
Nodes (9): PartnerRiderController, RiderVehicleType, BICYCLE, E_BIKE, MOTORCYCLE, OTHER, LocationRequest, RiderView (+1 more)

### Community 71 - "DevicePushToken"
Cohesion: 0.11
Nodes (3): RegisterDeviceRequest, UnregisterDeviceRequest, DevicePushToken

### Community 75 - "JobStatus"
Cohesion: 0.17
Nodes (5): JobStatus, CANCELLED, COMPLETED, IN_PROGRESS, OPEN

### Community 76 - "lombok.Getter"
Cohesion: 0.11
Nodes (4): CancelStayRequest, CreateOrderItemRequest, ReviewTopupRequest, UpdatePropertyRequest

### Community 78 - "MerchantController"
Cohesion: 0.09
Nodes (3): MerchantController, MerchantProductDTO, MerchantProductRequest

### Community 82 - "MerchantProduct"
Cohesion: 0.10
Nodes (3): MerchantProduct, MerchantMapper, MerchantProductRepository

### Community 88 - "AppealRepository"
Cohesion: 0.29
Nodes (4): AppealStatus, APPROVED, PENDING, REJECTED

### Community 92 - "PushCategory"
Cohesion: 0.12
Nodes (9): MuteRequest, PushCategory, ACCOUNT, CHAT, MY_GIGS, NEARBY_GIGS, ORDERS, RIDER_JOBS (+1 more)

### Community 100 - "lombok.RequiredArgsConstructor"
Cohesion: 0.04
Nodes (55): wegotcha-backend, AdminPartnerRiderController, AdminPropertyController, AdminTopupController, AppealController, ArrivalCodeController, ReportController, RiderOrderQuoteController (+47 more)

### Community 104 - "lombok.Builder"
Cohesion: 0.16
Nodes (9): TopupStatus, APPROVED, PENDING, REJECTED, AdminTopupRequestDTO, CodStatusDTO, DeliveryQuoteDTO, ScreeningUnlockResponse (+1 more)

### Community 109 - "OrderFeedbackServiceTest"
Cohesion: 0.10
Nodes (3): OrderFeedbackController, OrderFeedbackService, OrderFeedbackServiceTest

### Community 110 - "JobControllerTest.java"
Cohesion: 0.05
Nodes (16): AuthController, NotificationType, ACCOUNT, APPLICATION, GIG, NEARBY_DELIVERY, NEARBY_GIG, OFFER (+8 more)

### Community 123 - "com.fasterxml.jackson.databind.ObjectMapper"
Cohesion: 0.15
Nodes (4): OrderRouteService, Cached, Leg, RoadDistanceService

### Community 125 - "StayStatus"
Cohesion: 0.15
Nodes (7): StayStatus, CANCELLED, CHECKED_IN, COMPLETED, CONFIRMED, NO_SHOW, PENDING

### Community 134 - "ExpoPushClient"
Cohesion: 0.24
Nodes (3): ExpoPushClient, ExpoMessage, ExpoPushClientTest

### Community 136 - "ServiceCategory"
Cohesion: 0.22
Nodes (9): ServiceCategory, AIRCON, APPLIANCE_REPAIR, CARPENTRY, CLEANING, ELECTRICAL, OTHER, PAINTING (+1 more)

### Community 139 - "MerchantOrderStatus"
Cohesion: 0.08
Nodes (18): MerchantOrderStatus, CANCELLED, DELIVERED, EXPIRED, PENDING_MERCHANT, PENDING_PAYMENT, PICKED_UP, PREPARING (+10 more)

### Community 141 - "PushController.java"
Cohesion: 0.16
Nodes (9): PushController, Keys, SubscribeRequest, UnsubscribeRequest, DevicePushTokenRepository, NotificationMuteRepository, PushSubscriptionRepository, PushService (+1 more)

### Community 142 - "GigSourceType"
Cohesion: 0.25
Nodes (4): GigSourceType, MERCHANT, SERVICE, STANDARD

### Community 150 - "org.springframework.data.domain.Page"
Cohesion: 0.09
Nodes (7): PartnerRiderStatus, APPROVED, PENDING_ADMIN, REJECTED, SUSPENDED, GigcoinTopupRequestRepository, ReviewRepository

### Community 164 - "ChatPushListenerTest"
Cohesion: 0.15
Nodes (5): ChatMessageSentEvent, ChatPushListener, NotificationCreatedEvent, NotificationPushListener, ChatPushListenerTest

### Community 169 - "OfferStatus"
Cohesion: 0.33
Nodes (5): OfferStatus, ACCEPTED, PENDING_APPLICANT, PENDING_POSTER, REJECTED

### Community 171 - "ChatControllerSendPushTest"
Cohesion: 0.16
Nodes (3): SendMessageRequest, ChatControllerOrderThreadTest, ChatControllerSendPushTest

### Community 176 - "MessageType"
Cohesion: 0.29
Nodes (6): MessageType, APPEAL, MARKER, REPORT, SYSTEM, TEXT

### Community 178 - "StayCounterParty"
Cohesion: 0.50
Nodes (3): StayCounterParty, GUEST, OWNER

### Community 180 - "DriverReviewRequest"
Cohesion: 0.29
Nodes (5): DriverReviewRequest, Action, APPROVE, REJECT, SUSPEND

### Community 183 - ".moderate"
Cohesion: 0.15
Nodes (7): RiderModerationRequest, Action, APPROVE, REINSTATE, REJECT, SUSPEND, RiderOrderReleaser

### Community 184 - ".merchantOrders"
Cohesion: 0.16
Nodes (6): MerchantCategory, BAKERY, DRINKS, FOOD, OTHER, RETAIL

## Knowledge Gaps
- **166 isolated node(s):** `GIG`, `PICKUP`, `DELIVERY`, `STAY`, `DIRECT` (+161 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 1363 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **128 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `User` connect `User` to `.getId`, `JobControllerTest`, `PushSubscription`, `lombok.RequiredArgsConstructor`, `list`, `CodPolicy`, `Merchant`, `MerchantOrderService`, `ExpoPushClient`, `StayLifecycleServiceTest`, `AuthResponse`, `PushController.java`, `GigcoinTopupRequest`, `MerchantOrder`, `Report`, `ServiceProvider`, `StayBooking`, `MerchantOrderServiceTest`, `.acceptTerms`, `.searchOpenJobs`, `CurrentUser`, `PartnerRiderServiceTest`, `PropertyController`, `StayLifecycleService`, `PropertyControllerTest`, `org.junit.jupiter.api.Test`, `.push`, `Property`, `RiderOrderTimeoutServiceTest`, `AdminController`, `ApplicationController`, `OrderRouteServiceTest`, `StayLifecycleService`, `org.springframework.transaction.annotation.Transactional`, `ChatPushListenerTest`, `GigcoinTopupServiceTest`, `ArrivalCodeServiceTest`, `UserBlock`, `UserSummaryDTO`, `ChatControllerSendPushTest`, `StayControllerTest`, `.createTargetReport`, `.requireNonAdmin`, `org.junit.jupiter.api.Test`, `GigCoinTransaction`, `CurrentUser`, `.getId`, `PartnerRider`, `.register`, `.updateMyLocation`, `DevicePushToken`, `RiderJobFeedServiceTest`, `.searchNearbyGigsters`, `PushServiceTest`, `GigsterService`, `Notification`, `.book`, `PushCategory`, `.findByIdForUpdate`, `ChatNotificationServiceTest`, `lombok.RequiredArgsConstructor`, `.setUserStatus`, `ApplicationRepository.java`, `OrderFeedbackServiceTest`, `JobControllerTest.java`, `ReviewRepository`, `.now`, `NearbyGigNotifierTest`, `Review`, `AdminPropertyControllerTest`, `.delete`?**
  _High betweenness centrality (0.146) - this node is a cross-community bridge._
- **What connects `GIG`, `PICKUP`, `DELIVERY` to the rest of the system?**
  _166 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `MerchantOrderDTO` be split into smaller, more focused modules?**
  _Cohesion score 0.033173186913749715 - nodes in this community are weakly interconnected._
- **Why does `JobPostDTO` connect `JobPostDTO` to `.getId`, `JobControllerTest`, `list`, `OrderItem`, `GigSourceType`, `JobCategory`, `ApplicationController`, `UserSummaryDTO`, `StayStatus`, `.createFromGigster`, `.update`, `.create`, `.createFromService`, `ApplicationMapperTest.java`, `.searchNearbyGigsters`, `JobStatus`, `lombok.RequiredArgsConstructor`, `lombok.Builder`, `JobControllerTest.java`, `AdminGigDTO`?**
  _High betweenness centrality (0.042) - this node is a cross-community bridge._
- **Should `.getId` be split into smaller, more focused modules?**
  _Cohesion score 0.06253369272237197 - nodes in this community are weakly interconnected._
- **Why does `AdminOverviewDTO` connect `AdminOverviewDTO` to `BarangayStatsDTO`, `StayStatus`, `ApplicationStatus`, `org.springframework.data.jpa.repository.Query`?**
  _High betweenness centrality (0.038) - this node is a cross-community bridge._
- **Should `StayBookingDTO` be split into smaller, more focused modules?**
  _Cohesion score 0.0613107822410148 - nodes in this community are weakly interconnected._