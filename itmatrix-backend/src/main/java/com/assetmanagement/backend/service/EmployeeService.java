package com.assetmanagement.backend.service;

import com.assetmanagement.backend.dto.employee.EmployeeDtos.*;
import com.assetmanagement.backend.entity.*;
import com.assetmanagement.backend.repository.*;
import com.assetmanagement.backend.security.AuthorizationService;
import com.assetmanagement.backend.security.AuthorizedScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class EmployeeService {

    private static final Logger log = LoggerFactory.getLogger(EmployeeService.class);

    private final UserRepository userRepository;
    private final DeviceRepository deviceRepository;
    private final DeviceAssignmentRepository deviceAssignmentRepository;
    private final AccessoryAssignmentRepository accessoryAssignmentRepository;
    private final LicenseAssignmentRepository licenseAssignmentRepository;
    private final DeviceNetworkRepository deviceNetworkRepository;
    private final InstalledSoftwareRepository installedSoftwareRepository;
    private final VulnerabilityRepository vulnerabilityRepository;
    private final PasswordEncoder passwordEncoder;
    private final DeviceHeartbeatMonitorService heartbeatMonitorService;
    private final UserRoleRepository userRoleRepository;
    private final RoleRepository roleRepository;
    private final AuthorizationService authorizationService;
    private final NotificationRepository notificationRepository;
    private final AuditLogRepository auditLogRepository;
    private final EmployeeAccessAssignmentRepository employeeAccessAssignmentRepository;

    public EmployeeService(
            UserRepository userRepository,
            DeviceRepository deviceRepository,
            DeviceAssignmentRepository deviceAssignmentRepository,
            AccessoryAssignmentRepository accessoryAssignmentRepository,
            LicenseAssignmentRepository licenseAssignmentRepository,
            DeviceNetworkRepository deviceNetworkRepository,
            InstalledSoftwareRepository installedSoftwareRepository,
            VulnerabilityRepository vulnerabilityRepository,
            PasswordEncoder passwordEncoder,
            DeviceHeartbeatMonitorService heartbeatMonitorService,
            UserRoleRepository userRoleRepository,
            RoleRepository roleRepository,
            AuthorizationService authorizationService,
            NotificationRepository notificationRepository,
            AuditLogRepository auditLogRepository,
            EmployeeAccessAssignmentRepository employeeAccessAssignmentRepository) {
        this.userRepository = userRepository;
        this.deviceRepository = deviceRepository;
        this.deviceAssignmentRepository = deviceAssignmentRepository;
        this.accessoryAssignmentRepository = accessoryAssignmentRepository;
        this.licenseAssignmentRepository = licenseAssignmentRepository;
        this.deviceNetworkRepository = deviceNetworkRepository;
        this.installedSoftwareRepository = installedSoftwareRepository;
        this.vulnerabilityRepository = vulnerabilityRepository;
        this.passwordEncoder = passwordEncoder;
        this.heartbeatMonitorService = heartbeatMonitorService;
        this.userRoleRepository = userRoleRepository;
        this.roleRepository = roleRepository;
        this.authorizationService = authorizationService;
        this.notificationRepository = notificationRepository;
        this.auditLogRepository = auditLogRepository;
        this.employeeAccessAssignmentRepository = employeeAccessAssignmentRepository;
    }

    private static Double toDouble(BigDecimal val) {
        return val != null ? Double.valueOf(val.doubleValue()) : null;
    }

    private static Integer toInteger(BigDecimal val) {
        return val != null ? Integer.valueOf(val.intValue()) : null;
    }

    private static Integer toInteger(Long val) {
        return val != null ? Integer.valueOf(val.intValue()) : null;
    }

    private static Integer toInteger(Integer val) {
        return val;
    }

    // =========================================================
    // 1. EMPLOYEE METRICS
    // =========================================================
    @Transactional(readOnly = true)
    public EmployeeMetricsResponse getEmployeeMetrics() {
        AuthorizedScope scope = authorizationService.getAuthorizedScope("EMPLOYEES_DEVICES");
        if (scope.isAll()) {
            long totalEmployees = userRepository.count();

            List<Device> allDevices = deviceRepository.findAll();
            for (Device d : allDevices) {
                d.setConnectionStatus(heartbeatMonitorService.resolveEffectiveStatus(d));
            }

            long activeDevices = allDevices.stream()
                    .filter(d -> "ONLINE".equalsIgnoreCase(d.getConnectionStatus()))
                    .count();

            long inRepair = allDevices.stream()
                    .filter(d -> "REPAIR".equalsIgnoreCase(d.getDeviceStatus()) || "IN_REPAIR".equalsIgnoreCase(d.getDeviceStatus()))
                    .count();

            long inactiveDevices = allDevices.stream()
                    .filter(d -> "OFFLINE".equalsIgnoreCase(d.getConnectionStatus()) || "INACTIVE".equalsIgnoreCase(d.getDeviceStatus()))
                    .count();

            return new EmployeeMetricsResponse(totalEmployees, activeDevices, inRepair, inactiveDevices);
        }

        if (scope.isEmpty()) {
            return new EmployeeMetricsResponse(0L, 0L, 0L, 0L);
        }

        Set<Long> userIds = scope.employeeIds();
        long totalEmployees = userIds.size();

        Set<Long> deviceIds = authorizationService.resolveAuthorizedDeviceIds(scope);
        List<Device> devices = (deviceIds == null || deviceIds.isEmpty())
                ? Collections.emptyList()
                : deviceRepository.findByDeviceIdIn(deviceIds);
        for (Device d : devices) {
            d.setConnectionStatus(heartbeatMonitorService.resolveEffectiveStatus(d));
        }

        long activeDevices = devices.stream()
                .filter(d -> "ONLINE".equalsIgnoreCase(d.getConnectionStatus()))
                .count();

        long inRepair = devices.stream()
                .filter(d -> "REPAIR".equalsIgnoreCase(d.getDeviceStatus()) || "IN_REPAIR".equalsIgnoreCase(d.getDeviceStatus()))
                .count();

        long inactiveDevices = devices.stream()
                .filter(d -> "OFFLINE".equalsIgnoreCase(d.getConnectionStatus()) || "INACTIVE".equalsIgnoreCase(d.getDeviceStatus()))
                .count();

        return new EmployeeMetricsResponse(totalEmployees, activeDevices, inRepair, inactiveDevices);
    }

    // =========================================================
    // 1.5. CURRENT LOGGED IN EMPLOYEE PROFILE
    // =========================================================
    @Transactional(readOnly = true)
    public EmployeeProfileResponse getCurrentEmployeeProfile() {
        User currentUser = authorizationService.requireCurrentUser();
        return getEmployeeProfile(currentUser.getUserId());
    }

    // =========================================================
    // 2. EMPLOYEE LIST WITH SEARCH, FILTERING, PAGINATION
    // =========================================================
    @Transactional(readOnly = true)
    public EmployeeListResponse getEmployees(
            String search,
            String status,
            String role,
            int page,
            int size,
            String sortBy,
            String sortDir) {

        AuthorizedScope scope = authorizationService.getAuthorizedScope("EMPLOYEES_DEVICES");
        List<User> users;
        if (scope.isAll()) {
            users = userRepository.findAll();
        } else if (scope.isEmpty()) {
            return new EmployeeListResponse(Collections.emptyList(), 0, size > 0 ? size : 10, 0, 1, true);
        } else {
            users = userRepository.findByUserIdIn(scope.employeeIds());
        }
        Map<Long, DeviceAssignment> activeAssignmentsByUser = deviceAssignmentRepository.findByStatus("ACTIVE")
                .stream()
                .filter(da -> da.getUser() != null)
                .collect(Collectors.toMap(
                        da -> da.getUser().getUserId(),
                        da -> da,
                        (existing, replacement) -> existing
                ));

        // Map devices by currentUserId as backup
        Map<Long, Device> devicesByUserId = deviceRepository.findAll().stream()
                .filter(d -> d.getCurrentUserId() != null)
                .collect(Collectors.toMap(Device::getCurrentUserId, d -> d, (e, r) -> e));

        Map<Long, LocalDateTime> createdAtByUserId = new HashMap<>();
        List<EmployeeSummaryDto> list = new ArrayList<>();
        for (User user : users) {
            if (user.getUserId() != null && user.getCreatedAt() != null) {
                createdAtByUserId.put(user.getUserId(), user.getCreatedAt());
            }
            DeviceAssignment activeDa = activeAssignmentsByUser.get(user.getUserId());
            Device device = activeDa != null ? activeDa.getDevice() : devicesByUserId.get(user.getUserId());

            String fullName = java.util.stream.Stream.of(user.getFirstName(), user.getLastName())
                    .filter(s -> s != null && !s.isBlank())
                    .collect(Collectors.joining(" "))
                    .trim();
            if (fullName.isBlank()) {
                fullName = user.getFirstName() != null ? user.getFirstName() : "Employee " + user.getUserId();
            }

            EmployeeDeviceSummaryDto deviceDto = null;
            if (device != null) {
                String devName = device.getDeviceName() != null && !device.getDeviceName().isBlank()
                        ? device.getDeviceName()
                        : ((device.getBrand() != null ? device.getBrand() : "") + " " + (device.getModel() != null ? device.getModel() : "Laptop")).trim();

                String effectiveConn = heartbeatMonitorService.resolveEffectiveStatus(device);

                deviceDto = new EmployeeDeviceSummaryDto(
                        device.getDeviceId(),
                        devName,
                        device.getSerialNumber(),
                        device.getDeviceStatus() != null ? device.getDeviceStatus() : "ACTIVE",
                        effectiveConn,
                        device.getWarrantyEndDate()
                );
            }

            List<UserRole> userRoles = userRoleRepository.findByUser(user);
            String assignedRoleName = (userRoles != null && !userRoles.isEmpty())
                    ? userRoles.get(0).getRole().getRoleName()
                    : "EMPLOYEE";

            User reportingManager = user.getReportingManager();
            EmployeeSummaryDto dto = new EmployeeSummaryDto(
                    user.getUserId(),
                    user.getEmployeeCode(),
                    user.getFirstName(),
                    user.getLastName(),
                    fullName,
                    user.getEmail(),
                    user.getPhone(),
                    user.getDesignation() != null ? user.getDesignation() : "Employee",
                    assignedRoleName,
                    user.getAccountStatus() != null ? user.getAccountStatus() : "ACTIVE",
                    deviceDto,
                    reportingManager != null ? reportingManager.getUserId() : null,
                    UserService.formatFullName(reportingManager),
                    user.getProfileImage()
            );
            list.add(dto);
        }

        // Apply Status Filter (supports both account status e.g. ACTIVE/INACTIVE and device status e.g. ONLINE/OFFLINE/UNASSIGNED)
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            String filterStatus = status.trim();
            list = list.stream()
                    .filter(e -> {
                        if ("UNASSIGNED".equalsIgnoreCase(filterStatus)) {
                            return e.device() == null;
                        }
                        if ("ONLINE".equalsIgnoreCase(filterStatus) || "OFFLINE".equalsIgnoreCase(filterStatus)) {
                            return e.device() != null && filterStatus.equalsIgnoreCase(e.device().connectionStatus());
                        }
                        return filterStatus.equalsIgnoreCase(e.status())
                                || (e.device() != null && (
                                        filterStatus.equalsIgnoreCase(e.device().connectionStatus())
                                        || filterStatus.equalsIgnoreCase(e.device().deviceStatus())));
                    })
                    .collect(Collectors.toList());
        }

        // Apply Role Filter
        if (role != null && !role.isBlank() && !"ALL".equalsIgnoreCase(role)) {
            String filterRole = role.trim();
            list = list.stream()
                    .filter(e -> filterRole.equalsIgnoreCase(e.role()) || filterRole.equalsIgnoreCase(e.designation()))
                    .collect(Collectors.toList());
        }

        // Apply Search Filter
        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase().trim();
            list = list.stream().filter(e -> {
                boolean matchesName = e.fullName() != null && e.fullName().toLowerCase().contains(q);
                boolean matchesCode = e.employeeCode() != null && e.employeeCode().toLowerCase().contains(q);
                boolean matchesEmail = e.email() != null && e.email().toLowerCase().contains(q);
                boolean matchesRole = (e.role() != null && e.role().toLowerCase().contains(q))
                        || (e.designation() != null && e.designation().toLowerCase().contains(q));
                boolean matchesManager = e.reportingManagerName() != null
                        && e.reportingManagerName().toLowerCase().contains(q);
                boolean matchesDevice = e.device() != null && (
                        (e.device().deviceName() != null && e.device().deviceName().toLowerCase().contains(q)) ||
                        (e.device().serialNumber() != null && e.device().serialNumber().toLowerCase().contains(q)) ||
                        (e.device().connectionStatus() != null && e.device().connectionStatus().toLowerCase().contains(q))
                );
                return matchesName || matchesCode || matchesEmail || matchesRole || matchesManager || matchesDevice;
            }).collect(Collectors.toList());
        }

        // Sorting
        list.sort(buildEmployeeSortComparator(sortBy, sortDir, createdAtByUserId));

        long totalElements = list.size();
        int safePage = Math.max(0, page);
        int safeSize = size > 0 ? size : 10;
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);
        if (totalPages == 0) totalPages = 1;

        int fromIndex = safePage * safeSize;
        List<EmployeeSummaryDto> pagedContent;
        if (fromIndex >= totalElements) {
            pagedContent = Collections.emptyList();
        } else {
            int toIndex = Math.min(fromIndex + safeSize, (int) totalElements);
            pagedContent = list.subList(fromIndex, toIndex);
        }

        boolean last = (safePage + 1) >= totalPages;
        return new EmployeeListResponse(pagedContent, safePage, safeSize, totalElements, totalPages, last);
    }

    // =========================================================
    // 3. AVAILABLE DEVICES FOR ASSIGNMENT
    // =========================================================
    @Transactional(readOnly = true)
    public AvailableDevicesResponse getAvailableDevices() {
        Set<Long> activelyAssignedDeviceIds = deviceAssignmentRepository.findByStatus("ACTIVE")
                .stream()
                .filter(da -> da.getDevice() != null)
                .map(da -> da.getDevice().getDeviceId())
                .collect(Collectors.toSet());

        List<AvailableDeviceDto> available = deviceRepository.findAll().stream()
                .filter(d -> d.getCurrentUserId() == null && !activelyAssignedDeviceIds.contains(d.getDeviceId()))
                .filter(d -> !"REPAIR".equalsIgnoreCase(d.getDeviceStatus()) && !"RETIRED".equalsIgnoreCase(d.getDeviceStatus()))
                .map(d -> {
                    String devName = d.getDeviceName() != null && !d.getDeviceName().isBlank()
                            ? d.getDeviceName()
                            : ((d.getBrand() != null ? d.getBrand() : "") + " " + (d.getModel() != null ? d.getModel() : "Laptop")).trim();

                    String os = d.getOsName() != null ? d.getOsName() : "Windows 11";
                    String cpu = d.getCpu() != null ? d.getCpu() : (d.getCpuName() != null ? d.getCpuName() : "Intel Core i7");

                    return new AvailableDeviceDto(
                            d.getDeviceId(),
                            d.getSerialNumber(),
                            devName,
                            d.getBrand() != null ? d.getBrand() : "Unknown",
                            d.getModel() != null ? d.getModel() : "Laptop",
                            d.getDeviceStatus() != null ? d.getDeviceStatus() : "ACTIVE",
                            heartbeatMonitorService.resolveEffectiveStatus(d),
                            os,
                            cpu,
                            "UNASSIGNED"
                    );
                })
                .toList();

        return new AvailableDevicesResponse(available.size(), available);
    }

    // =========================================================
    // 4. DEVICE SERIAL LOOKUP & ASSIGNABILITY VALIDATION
    // =========================================================
    @Transactional(readOnly = true)
    public DeviceLookupResponse getDeviceBySerial(String serialNumber) {
        if (serialNumber == null || serialNumber.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Serial number cannot be blank");
        }

        String cleanSerial = serialNumber.trim();
        Device device = deviceRepository.findBySerialNumberIgnoreCase(cleanSerial)
                .orElseGet(() -> deviceRepository.findBySerialNumber(cleanSerial)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "No registered device found with this serial number: " + cleanSerial)));

        String devName = device.getDeviceName() != null && !device.getDeviceName().isBlank()
                ? device.getDeviceName()
                : ((device.getBrand() != null ? device.getBrand() : "") + " " + (device.getModel() != null ? device.getModel() : "Laptop")).trim();

        boolean isAssigned = device.getCurrentUserId() != null ||
                deviceAssignmentRepository.findBySerialNumberIgnoreCaseAndStatus(cleanSerial, "ACTIVE").isPresent();

        boolean isRepair = "REPAIR".equalsIgnoreCase(device.getDeviceStatus()) || "IN_REPAIR".equalsIgnoreCase(device.getDeviceStatus());
        boolean isRetired = "RETIRED".equalsIgnoreCase(device.getDeviceStatus());

        boolean assignable = !isAssigned && !isRepair && !isRetired;
        String assignmentStatus = isAssigned ? "ASSIGNED" : "UNASSIGNED";

        String message;
        if (isAssigned) {
            message = "Device is already assigned to an employee";
        } else if (isRepair) {
            message = "Device is currently in repair and cannot be assigned";
        } else if (isRetired) {
            message = "Device is retired and cannot be assigned";
        } else {
            message = "Device is available for assignment";
        }

        return new DeviceLookupResponse(
                device.getDeviceId(),
                device.getSerialNumber(),
                devName,
                device.getBrand() != null ? device.getBrand() : "OEM",
                device.getModel() != null ? device.getModel() : "Workstation",
                device.getDeviceStatus() != null ? device.getDeviceStatus() : "ACTIVE",
                heartbeatMonitorService.resolveEffectiveStatus(device),
                assignmentStatus,
                assignable,
                message
        );
    }

    // =========================================================
    // 5. CREATE EMPLOYEE
    // =========================================================
    @Transactional
    public CreateEmployeeResponse createEmployee(CreateEmployeeRequest request) {
        authorizationService.validateAccess("EMPLOYEES_DEVICES", "WRITE");

        if (userRepository.existsByEmployeeCode(request.employeeCode())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Employee code already exists: " + request.employeeCode());
        }

        if (userRepository.existsByEmail(request.email())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email address already exists: " + request.email());
        }

        User user = new User();
        user.setEmployeeCode(request.employeeCode().trim());
        user.setFirstName(request.firstName().trim());
        user.setLastName(request.lastName() != null ? request.lastName().trim() : "");
        user.setEmail(request.email().trim());
        user.setPhone(request.phone() != null ? request.phone().trim() : "");
        user.setDesignation(request.designation() != null ? request.designation().trim() : "Software Engineer");
        user.setReportingManager(UserService.resolveReportingManager(userRepository, request.reportingManagerId(), null));
        if (request.profileImage() != null) {
            user.setProfileImage(resolveAndValidateProfileImage(request.profileImage()));
        }
        user.setDateOfJoining(request.dateOfJoining() != null ? request.dateOfJoining() : LocalDate.now());
        user.setAccountStatus("ACTIVE");
        user.setMustChangePassword(true);

        String rawPassword = (request.password() != null && !request.password().isBlank()) ? request.password() : "Password@123";
        user.setPasswordHash(passwordEncoder.encode(rawPassword));

        User savedUser = userRepository.save(user);

        // Resolve device assignment mode
        String mode = "NONE";
        String targetSerial = null;
        Long targetDeviceId = null;

        if (request.deviceAssignment() != null) {
            mode = request.deviceAssignment().mode() != null ? request.deviceAssignment().mode().toUpperCase() : "NONE";
            targetSerial = request.deviceAssignment().serialNumber();
            targetDeviceId = request.deviceAssignment().deviceId();
        } else if (request.serialNumber() != null && !request.serialNumber().isBlank()) {
            mode = "SERIAL_NUMBER";
            targetSerial = request.serialNumber();
        } else if (request.deviceId() != null) {
            mode = "DEVICE_ID";
            targetDeviceId = request.deviceId();
        }

        AssignedDeviceSummaryDto assignedDeviceDto = null;

        final String finalSerial = targetSerial;
        final Long finalDeviceId = targetDeviceId;

        if (!"NONE".equalsIgnoreCase(mode)) {
            Device device = null;
            if ("SERIAL_NUMBER".equalsIgnoreCase(mode) && finalSerial != null && !finalSerial.isBlank()) {
                device = deviceRepository.findBySerialNumberIgnoreCase(finalSerial.trim())
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND, "Device not found with serial number: " + finalSerial));
            } else if (finalDeviceId != null) {
                device = deviceRepository.findById(finalDeviceId)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND, "Device not found with ID: " + finalDeviceId));
            }

            if (device != null) {
                // Check if device is already actively assigned
                boolean isAlreadyAssigned = device.getCurrentUserId() != null ||
                        deviceAssignmentRepository.findBySerialNumberIgnoreCaseAndStatus(device.getSerialNumber(), "ACTIVE").isPresent();
                if (isAlreadyAssigned) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Device " + device.getSerialNumber() + " is already assigned to another user");
                }

                // Check lifecycle status
                if ("REPAIR".equalsIgnoreCase(device.getDeviceStatus()) || "RETIRED".equalsIgnoreCase(device.getDeviceStatus())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Device " + device.getSerialNumber() + " is not available for assignment (status: " + device.getDeviceStatus() + ")");
                }

                // Assign
                device.setCurrentUserId(savedUser.getUserId());
                device.setDeviceStatus("ACTIVE");
                device = deviceRepository.save(device);

                DeviceAssignment da = new DeviceAssignment();
                da.setDevice(device);
                da.setUser(savedUser);
                da.setSerialNumber(device.getSerialNumber());
                da.setAssignedAt(LocalDateTime.now());
                da.setStatus("ACTIVE");
                deviceAssignmentRepository.save(da);

                String devName = device.getDeviceName() != null ? device.getDeviceName() : (device.getBrand() + " " + device.getModel());
                assignedDeviceDto = new AssignedDeviceSummaryDto(
                        device.getDeviceId(),
                        device.getSerialNumber(),
                        devName,
                        "ASSIGNED"
                );
            }
        }

        // Role Assignment for newly created employee
        Role assignedRole = null;
        if (request.roleId() != null) {
            assignedRole = roleRepository.findById(request.roleId()).orElse(null);
        } else if (request.roleName() != null && !request.roleName().isBlank()) {
            assignedRole = roleRepository.findByRoleNameIgnoreCase(request.roleName().trim()).orElse(null);
        }
        if (assignedRole == null) {
            assignedRole = roleRepository.findByRoleName("EMPLOYEE").orElse(null);
        }
        if (assignedRole != null) {
            UserRole userRole = new UserRole();
            userRole.setUser(savedUser);
            userRole.setRole(assignedRole);
            userRole.setAssignedAt(LocalDateTime.now());
            userRoleRepository.save(userRole);
        }

        String finalRoleName = assignedRole != null ? assignedRole.getRoleName() : "EMPLOYEE";

        User savedManager = savedUser.getReportingManager();
        EmployeeCreatedDto empDto = new EmployeeCreatedDto(
                savedUser.getUserId(),
                savedUser.getEmployeeCode(),
                savedUser.getFirstName(),
                savedUser.getLastName(),
                savedUser.getEmail(),
                savedUser.getDesignation(),
                savedUser.getAccountStatus(),
                finalRoleName,
                savedManager != null ? savedManager.getUserId() : null,
                UserService.formatFullName(savedManager),
                savedUser.getProfileImage()
        );

        return new CreateEmployeeResponse("Employee created successfully", empDto, assignedDeviceDto);
    }

    // =========================================================
    // 5. UPDATE EMPLOYEE
    // =========================================================
    @Transactional
    public EmployeeProfileResponse updateEmployee(Long employeeId, UpdateEmployeeRequest request) {
        authorizationService.validateAccess("EMPLOYEES_DEVICES", "WRITE");
        User user = getUserOrThrow(employeeId);

        // Check employeeCode collision
        String newCode = request.employeeCode().trim();
        if (!newCode.equalsIgnoreCase(user.getEmployeeCode())) {
            userRepository.findByEmployeeCode(newCode).ifPresent(existing -> {
                if (!existing.getUserId().equals(user.getUserId())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Employee code already exists: " + newCode);
                }
            });
            user.setEmployeeCode(newCode);
        }

        // Check email collision
        String newEmail = request.email().trim();
        if (!newEmail.equalsIgnoreCase(user.getEmail())) {
            userRepository.findByEmail(newEmail).ifPresent(existing -> {
                if (!existing.getUserId().equals(user.getUserId())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Email address already exists: " + newEmail);
                }
            });
            user.setEmail(newEmail);
        }

        user.setFirstName(request.firstName().trim());
        user.setLastName(request.lastName() != null ? request.lastName().trim() : "");
        user.setPhone(request.phone() != null ? request.phone().trim() : "");
        user.setDesignation(request.designation() != null ? request.designation().trim() : "Software Engineer");
        if (request.reportingManagerId() != null) {
            user.setReportingManager(request.reportingManagerId() <= 0
                    ? null
                    : UserService.resolveReportingManager(userRepository, request.reportingManagerId(), employeeId));
        }

        if (request.profileImage() != null) {
            user.setProfileImage(resolveAndValidateProfileImage(request.profileImage()));
        }

        if (request.dateOfJoining() != null) {
            user.setDateOfJoining(request.dateOfJoining());
        }

        if (request.accountStatus() != null && !request.accountStatus().isBlank()) {
            user.setAccountStatus(request.accountStatus().trim().toUpperCase());
        }

        // Role update
        Role targetRole = null;
        if (request.roleId() != null) {
            targetRole = roleRepository.findById(request.roleId()).orElse(null);
        } else if (request.roleName() != null && !request.roleName().isBlank()) {
            targetRole = roleRepository.findByRoleNameIgnoreCase(request.roleName().trim()).orElse(null);
        }
        if (targetRole != null) {
            userRoleRepository.deleteByUser(user);
            UserRole userRole = new UserRole();
            userRole.setUser(user);
            userRole.setRole(targetRole);
            userRole.setAssignedAt(LocalDateTime.now());
            userRoleRepository.save(userRole);
        }

        // Device assignment handling
        String mode = null;
        String targetSerial = null;
        Long targetDeviceId = null;

        if (request.deviceAssignment() != null) {
            mode = request.deviceAssignment().mode() != null ? request.deviceAssignment().mode().toUpperCase() : null;
            targetSerial = request.deviceAssignment().serialNumber();
            targetDeviceId = request.deviceAssignment().deviceId();
        } else if (request.serialNumber() != null && !request.serialNumber().isBlank()) {
            mode = "SERIAL_NUMBER";
            targetSerial = request.serialNumber();
        } else if (request.deviceId() != null) {
            mode = "DEVICE_ID";
            targetDeviceId = request.deviceId();
        }

        if (mode != null) {
            final String finalTargetSerial = targetSerial;
            final Long finalTargetDeviceId = targetDeviceId;
            final Long currentUserId = user.getUserId();

            if ("NONE".equalsIgnoreCase(mode)) {
                unassignDevice(employeeId);
            } else if ("SERIAL_NUMBER".equalsIgnoreCase(mode) || "DEVICE_ID".equalsIgnoreCase(mode)) {
                Device targetDevice = null;
                if ("SERIAL_NUMBER".equalsIgnoreCase(mode) && finalTargetSerial != null && !finalTargetSerial.isBlank()) {
                    targetDevice = deviceRepository.findBySerialNumberIgnoreCase(finalTargetSerial.trim())
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Device not found with serial number: " + finalTargetSerial));
                } else if (finalTargetDeviceId != null) {
                    targetDevice = deviceRepository.findById(finalTargetDeviceId)
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Device not found with ID: " + finalTargetDeviceId));
                }

                if (targetDevice != null) {
                    boolean isAlreadyAssignedToThisUser = currentUserId.equals(targetDevice.getCurrentUserId());
                    if (!isAlreadyAssignedToThisUser) {
                        boolean isAssignedToOther = (targetDevice.getCurrentUserId() != null && !targetDevice.getCurrentUserId().equals(currentUserId)) ||
                                deviceAssignmentRepository.findBySerialNumberIgnoreCaseAndStatus(targetDevice.getSerialNumber(), "ACTIVE")
                                        .filter(da -> !da.getUser().getUserId().equals(currentUserId))
                                        .isPresent();
                        if (isAssignedToOther) {
                            throw new ResponseStatusException(HttpStatus.CONFLICT, "Device " + targetDevice.getSerialNumber() + " is currently assigned to another user");
                        }

                        if ("REPAIR".equalsIgnoreCase(targetDevice.getDeviceStatus()) || "RETIRED".equalsIgnoreCase(targetDevice.getDeviceStatus())) {
                            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Device " + targetDevice.getSerialNumber() + " is not available for assignment (status: " + targetDevice.getDeviceStatus() + ")");
                        }

                        unassignDevice(employeeId);

                        targetDevice.setCurrentUserId(user.getUserId());
                        targetDevice.setDeviceStatus("ACTIVE");
                        deviceRepository.save(targetDevice);

                        DeviceAssignment da = new DeviceAssignment();
                        da.setDevice(targetDevice);
                        da.setUser(user);
                        da.setSerialNumber(targetDevice.getSerialNumber());
                        da.setAssignedAt(LocalDateTime.now());
                        da.setStatus("ACTIVE");
                        deviceAssignmentRepository.save(da);
                    }
                }
            }
        }

        userRepository.save(user);
        return getEmployeeProfile(employeeId);
    }

    // =========================================================
    // 5.5. DELETE EMPLOYEE
    // =========================================================
    @Transactional
    public void deleteEmployee(Long employeeId) {
        authorizationService.validateAccess("EMPLOYEES_DEVICES", "WRITE");
        User user = getUserOrThrow(employeeId);

        // 1. Unassign and release active device
        deviceRepository.findByCurrentUserId(employeeId).ifPresent(d -> {
            d.setCurrentUserId(null);
            deviceRepository.save(d);
        });

        // 2. Remove device assignments
        List<DeviceAssignment> deviceAssignments = deviceAssignmentRepository.findByUser_UserId(employeeId);
        if (!deviceAssignments.isEmpty()) {
            deviceAssignmentRepository.deleteAll(deviceAssignments);
        }

        // 3. Return accessory stock and delete assignments
        List<AccessoryAssignment> accessoryAssignments = accessoryAssignmentRepository.findByUser_UserId(employeeId);
        if (!accessoryAssignments.isEmpty()) {
            for (AccessoryAssignment aa : accessoryAssignments) {
                if ("ACTIVE".equalsIgnoreCase(aa.getStatus()) && aa.getAccessory() != null) {
                    Accessory acc = aa.getAccessory();
                    int qty = aa.getQuantity() != null ? aa.getQuantity() : 1;
                    acc.setAvailableQuantity((acc.getAvailableQuantity() != null ? acc.getAvailableQuantity() : 0) + qty);
                }
            }
            accessoryAssignmentRepository.deleteAll(accessoryAssignments);
        }

        // 4. Return license seats and delete assignments
        List<LicenseAssignment> licenseAssignments = licenseAssignmentRepository.findByUser_UserId(employeeId);
        if (!licenseAssignments.isEmpty()) {
            for (LicenseAssignment la : licenseAssignments) {
                if ("ACTIVE".equalsIgnoreCase(la.getStatus()) && la.getLicense() != null) {
                    License lic = la.getLicense();
                    lic.setAvailableQuantity((lic.getAvailableQuantity() != null ? lic.getAvailableQuantity() : 0) + 1);
                }
            }
            licenseAssignmentRepository.deleteAll(licenseAssignments);
        }

        // 5. Delete manager/employee access relationships
        employeeAccessAssignmentRepository.deleteByManager_UserId(employeeId);
        employeeAccessAssignmentRepository.deleteByEmployee_UserId(employeeId);

        // 6. Nullify notifications user reference
        List<Notification> notifications = notificationRepository.findByUser_UserIdOrderByCreatedAtDesc(employeeId);
        if (!notifications.isEmpty()) {
            for (Notification n : notifications) {
                n.setUser(null);
            }
            notificationRepository.saveAll(notifications);
        }

        // 7. Nullify audit log user reference
        List<AuditLog> auditLogs = auditLogRepository.findByUser_UserId(employeeId);
        if (!auditLogs.isEmpty()) {
            for (AuditLog a : auditLogs) {
                a.setUser(null);
            }
            auditLogRepository.saveAll(auditLogs);
        }

        // 8. Delete user roles
        userRoleRepository.deleteByUser(user);

        // 8.5. Clear self-referencing reporting_manager pointers before deleting user
        userRepository.clearReportingManagerByManagerId(employeeId);

        // 9. Delete user
        userRepository.delete(user);
    }

    @Transactional
    public EmployeeProfileResponse updateProfileImage(Long employeeId, String profileImage) {
        User currentUser = authorizationService.requireCurrentUser();
        boolean isSelf = currentUser.getUserId() != null && currentUser.getUserId().equals(employeeId);
        if (!isSelf) {
            authorizationService.validateEmployeeAccess(employeeId, "EMPLOYEES_DEVICES", "WRITE");
        }
        User user = getUserOrThrow(employeeId);
        user.setProfileImage(resolveAndValidateProfileImage(profileImage));
        userRepository.save(user);
        return getEmployeeProfile(employeeId);
    }

    private String resolveAndValidateProfileImage(String rawProfileImage) {
        if (rawProfileImage == null) {
            return null;
        }
        String trimmed = rawProfileImage.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 3_000_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Profile image payload is too large (max 2 MB image file).");
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        boolean isAllowedDataUrl = lower.startsWith("data:image/png;base64,")
                || lower.startsWith("data:image/jpeg;base64,")
                || lower.startsWith("data:image/jpg;base64,")
                || lower.startsWith("data:image/webp;base64,")
                || lower.startsWith("data:image/gif;base64,");
        boolean isAllowedPath = lower.startsWith("https://")
                || lower.startsWith("http://")
                || lower.startsWith("/avatars/");
        if (!isAllowedDataUrl && !isAllowedPath) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported profile image format. Please upload a PNG, JPG, WEBP, or GIF image.");
        }
        return trimmed;
    }

    @Transactional
    public EmployeeProfileResponse updateReportingManager(Long employeeId, Long reportingManagerId) {
        authorizationService.validateAccess("EMPLOYEES_DEVICES", "WRITE");
        User user = getUserOrThrow(employeeId);
        user.setReportingManager(reportingManagerId == null || reportingManagerId <= 0
                ? null
                : UserService.resolveReportingManager(userRepository, reportingManagerId, employeeId));
        userRepository.save(user);
        return getEmployeeProfile(employeeId);
    }

    @Transactional(readOnly = true)
    public List<EmployeeSummaryDto> getDirectReports(Long managerId) {
        authorizationService.validateEmployeeAccess(managerId, "EMPLOYEES_DEVICES", "READ");
        getUserOrThrow(managerId);
        List<User> reports = userRepository.findByReportingManager_UserId(managerId);
        List<EmployeeSummaryDto> dtos = new ArrayList<>();
        for (User u : reports) {
            DeviceAssignment activeDa = deviceAssignmentRepository.findByUser_UserIdAndStatus(u.getUserId(), "ACTIVE").orElse(null);
            Device device = activeDa != null ? activeDa.getDevice() : deviceRepository.findByCurrentUserId(u.getUserId()).orElse(null);
            String fullName = UserService.formatFullName(u);
            if (fullName == null) {
                fullName = "Employee " + u.getUserId();
            }
            EmployeeDeviceSummaryDto deviceDto = null;
            if (device != null) {
                String devName = device.getDeviceName() != null && !device.getDeviceName().isBlank()
                        ? device.getDeviceName()
                        : ((device.getBrand() != null ? device.getBrand() : "") + " " + (device.getModel() != null ? device.getModel() : "Laptop")).trim();
                deviceDto = new EmployeeDeviceSummaryDto(
                        device.getDeviceId(),
                        devName,
                        device.getSerialNumber(),
                        device.getDeviceStatus() != null ? device.getDeviceStatus() : "ACTIVE",
                        heartbeatMonitorService.resolveEffectiveStatus(device),
                        device.getWarrantyEndDate()
                );
            }
            List<UserRole> roles = userRoleRepository.findByUser(u);
            String assignedRole = (roles != null && !roles.isEmpty()) ? roles.get(0).getRole().getRoleName() : "EMPLOYEE";
            User rm = u.getReportingManager();
            dtos.add(new EmployeeSummaryDto(
                    u.getUserId(),
                    u.getEmployeeCode(),
                    u.getFirstName(),
                    u.getLastName(),
                    fullName,
                    u.getEmail(),
                    u.getPhone(),
                    u.getDesignation() != null ? u.getDesignation() : "Employee",
                    assignedRole,
                    u.getAccountStatus() != null ? u.getAccountStatus() : "ACTIVE",
                    deviceDto,
                    rm != null ? rm.getUserId() : null,
                    UserService.formatFullName(rm),
                    u.getProfileImage()
            ));
        }
        return dtos;
    }

    // =========================================================
    // 6. EMPLOYEE PROFILE DETAILS
    // =========================================================
    @Transactional(readOnly = true)
    public EmployeeProfileResponse getEmployeeProfile(Long employeeId) {
        authorizationService.validateEmployeeAccess(employeeId, "EMPLOYEES_DEVICES", "READ");
        User user = getUserOrThrow(employeeId);

        DeviceAssignment activeDa = deviceAssignmentRepository.findByUser_UserIdAndStatus(user.getUserId(), "ACTIVE")
                .orElse(null);

        Device device = activeDa != null ? activeDa.getDevice() : deviceRepository.findByCurrentUserId(user.getUserId()).orElse(null);

        EmployeeAssignedDeviceDto assignedDeviceDto = null;
        if (device != null) {
            String devName = device.getDeviceName() != null && !device.getDeviceName().isBlank()
                    ? device.getDeviceName()
                    : ((device.getBrand() != null ? device.getBrand() : "") + " " + (device.getModel() != null ? device.getModel() : "Laptop")).trim();

            String os = device.getOsName();

            assignedDeviceDto = new EmployeeAssignedDeviceDto(
                    device.getDeviceId(),
                    devName,
                    device.getSerialNumber(),
                    device.getDeviceStatus() != null ? device.getDeviceStatus() : "ACTIVE",
                    heartbeatMonitorService.resolveEffectiveStatus(device),
                    os
            );
        }

        // Summary counts
        int deviceCount = device != null ? 1 : 0;
        int accessoryCount = (int) accessoryAssignmentRepository.findByUser_UserId(user.getUserId())
                .stream().filter(a -> "ACTIVE".equalsIgnoreCase(a.getStatus())).count();
        int softwareCount = device != null ? installedSoftwareRepository.findByDevice_DeviceId(device.getDeviceId()).size() : 0;
        int vulnerabilityCount = device != null ? vulnerabilityRepository.findByDevice_DeviceId(device.getDeviceId()).size() : 0;
        int licenseCount = (int) licenseAssignmentRepository.findByUser_UserId(user.getUserId())
                .stream().filter(la -> "ACTIVE".equalsIgnoreCase(la.getStatus())).count();

        EmployeeSummaryCountsDto summaryCounts = new EmployeeSummaryCountsDto(
                deviceCount, accessoryCount, softwareCount, vulnerabilityCount, licenseCount
        );

        String fullName = java.util.stream.Stream.of(user.getFirstName(), user.getLastName())
                .filter(s -> s != null && !s.isBlank())
                .collect(Collectors.joining(" "))
                .trim();
        if (fullName.isBlank()) {
            fullName = user.getFirstName();
        }

        User reportingManager = user.getReportingManager();
        Long reportingManagerId = reportingManager != null ? reportingManager.getUserId() : null;
        String reportingManagerName = UserService.formatFullName(reportingManager);
        EmployeeReportsToDto reportsTo = reportingManager != null
                ? new EmployeeReportsToDto(
                        reportingManager.getUserId(),
                        reportingManagerName,
                        reportingManager.getDesignation() != null ? reportingManager.getDesignation() : "Manager"
                )
                : null;

        return new EmployeeProfileResponse(
                user.getUserId(),
                user.getEmployeeCode(),
                user.getFirstName(),
                user.getLastName(),
                fullName,
                user.getEmail(),
                user.getPhone() != null ? user.getPhone() : "+1 (555) 010-0000",
                user.getDesignation() != null ? user.getDesignation() : "Software Engineer",
                "Enterprise Technology & Engineering",
                "Corporate Headquarters",
                user.getAccountStatus() != null ? user.getAccountStatus() : "ACTIVE",
                user.getDateOfJoining() != null ? user.getDateOfJoining() : LocalDate.of(2023, 11, 18),
                reportsTo,
                assignedDeviceDto,
                summaryCounts,
                reportingManagerId,
                reportingManagerName,
                user.getProfileImage()
        );
    }

    // =========================================================
    // 7. EMPLOYEE DEVICE DETAILS TAB
    // =========================================================
    @Transactional(readOnly = true)
    public EmployeeDeviceDetailsResponse getEmployeeDevice(Long employeeId) {
        authorizationService.validateEmployeeAccess(employeeId, "EMPLOYEES_DEVICES", "READ");
        User user = getUserOrThrow(employeeId);

        DeviceAssignment activeDa = deviceAssignmentRepository.findByUser_UserIdAndStatus(user.getUserId(), "ACTIVE")
                .orElse(null);
        Device device = activeDa != null ? activeDa.getDevice() : deviceRepository.findByCurrentUserId(user.getUserId()).orElse(null);

        if (device == null) {
            return new EmployeeDeviceDetailsResponse(user.getUserId(), null);
        }

        // Build Structured Device DTO
        String devName = device.getDeviceName() != null && !device.getDeviceName().isBlank()
                ? device.getDeviceName()
                : ((device.getBrand() != null ? device.getBrand() : "") + " " + (device.getModel() != null ? device.getModel() : "Laptop")).trim();

        DeviceOsDto osDto = (device.getOsName() != null || device.getOsVersion() != null)
                ? new DeviceOsDto(device.getOsName(), device.getOsVersion(), device.getOsArchitecture())
                : null;

        DeviceCpuDto cpuDto = (device.getCpuName() != null || device.getCpu() != null || device.getCpuCores() != null)
                ? new DeviceCpuDto(
                        device.getCpuName() != null ? device.getCpuName() : device.getCpu(),
                        device.getCpuCores(),
                        device.getCpuThreads(),
                        toInteger(device.getCpuFrequencyMhz()),
                        toDouble(device.getCpuUsagePercent()),
                        toDouble(device.getCpuTemperature())
                )
                : null;

        BigDecimal rawMem = device.getRamTotalGb() != null ? device.getRamTotalGb() : device.getRamGb();
        Double memTotal = toDouble(rawMem);
        DeviceMemoryDto memDto = memTotal != null
                ? new DeviceMemoryDto(
                        memTotal,
                        toDouble(device.getRamUsedGb()),
                        toDouble(device.getRamAvailableGb()),
                        toDouble(device.getRamUsagePercent()),
                        device.getRamType(),
                        toInteger(device.getRamSpeedMhz())
                )
                : null;

        BigDecimal rawStorage = device.getStorageTotalGb() != null ? device.getStorageTotalGb() : device.getSsdCapacityGb();
        Double storageTotal = toDouble(rawStorage);
        DeviceStorageDto storageDto = storageTotal != null
                ? new DeviceStorageDto(
                        storageTotal,
                        toDouble(device.getStorageUsedGb() != null ? device.getStorageUsedGb() : device.getSsdUsedGb()),
                        toDouble(device.getStorageAvailableGb() != null ? device.getStorageAvailableGb() : device.getSsdAvailableGb()),
                        device.getStorageHealth() != null ? device.getStorageHealth() : device.getSsdHealth()
                )
                : null;

        DeviceBatteryDto batteryDto = device.getBatteryPercentage() != null
                ? new DeviceBatteryDto(
                        toInteger(device.getBatteryPercentage()),
                        toDouble(device.getBatteryHealthPercent()),
                        device.getBatteryCharging(),
                        device.getBatteryCycleCount()
                )
                : null;

        DeviceSecurityDto secDto = (device.getBitlockerEnabled() != null || device.getTpmVersion() != null)
                ? new DeviceSecurityDto(
                        device.getBitlockerEnabled() != null ? (Boolean.TRUE.equals(device.getBitlockerEnabled()) ? "ON" : "OFF") : null,
                        device.getBitlockerEncryptionMethod(),
                        device.getTpmVersion(),
                        device.getSecureBootEnabled()
                )
                : null;

        List<DeviceNetworkAdapterDto> netAdapters = deviceNetworkRepository.findByDevice_DeviceId(device.getDeviceId())
                .stream()
                .map(n -> new DeviceNetworkAdapterDto(
                        n.getInterfaceName() != null ? n.getInterfaceName() : "Network Adapter",
                        n.getMacAddress() != null ? n.getMacAddress() : "—",
                        n.getIpv4Address() != null ? n.getIpv4Address() : "—",
                        n.getIpv6Address() != null ? n.getIpv6Address() : "—",
                        n.getInterfaceType() != null ? n.getInterfaceType() : "Physical",
                        n.getConnectionStatus() != null ? n.getConnectionStatus() : "OFFLINE"
                ))
                .toList();

        String effectiveConn = heartbeatMonitorService.resolveEffectiveStatus(device);

        DeviceAgentDto agentDto = new DeviceAgentDto(
                effectiveConn,
                device.getAgentVersion(),
                device.getLastSeenAt(),
                device.getUptimeSeconds()
        );

        DeviceBiosDto biosDto = (device.getBiosManufacturer() != null || device.getBiosVersion() != null || device.getBiosReleaseDate() != null)
                ? new DeviceBiosDto(device.getBiosManufacturer(), device.getBiosVersion(), device.getBiosReleaseDate())
                : null;

        DeviceSystemStateDto sysStateDto = (device.getBootTime() != null || device.getUptimeSeconds() != null || device.getProcessCount() != null || device.getThreadCount() != null)
                ? new DeviceSystemStateDto(device.getBootTime(), device.getUptimeSeconds(), device.getProcessCount(), device.getThreadCount())
                : null;

        StructuredDeviceDto structured = new StructuredDeviceDto(
                device.getDeviceId(),
                devName,
                device.getAssetTag(),
                device.getSerialNumber(),
                device.getBrand(),
                device.getModel(),
                device.getDeviceStatus() != null ? device.getDeviceStatus() : "ACTIVE",
                effectiveConn,
                device.getLastSeenAt(),
                device.getWarrantyEndDate(),
                device.getPurchaseDate(),
                device.getHostname(),
                osDto,
                cpuDto,
                memDto,
                storageDto,
                batteryDto,
                secDto,
                netAdapters,
                agentDto,
                biosDto,
                sysStateDto,
                device.getBiosManufacturer(),
                device.getBiosVersion(),
                device.getBiosReleaseDate(),
                device.getBootTime(),
                device.getUptimeSeconds(),
                device.getProcessCount(),
                device.getThreadCount()
        );

        return new EmployeeDeviceDetailsResponse(user.getUserId(), structured);
    }

    // =========================================================
    // 8. DEVICE HISTORY
    // =========================================================
    @Transactional(readOnly = true)
    public DeviceHistoryResponse getDeviceHistory(Long deviceId, int page, int size) {
        authorizationService.validateDeviceAccess(deviceId, "EMPLOYEES_DEVICES", "READ");
        List<DeviceAssignment> assignments = deviceAssignmentRepository.findByDevice_DeviceIdOrderByAssignedAtAsc(deviceId);

        List<DeviceHistoryEventDto> content = assignments.stream().map(a -> {
            User u = a.getUser();
            String empCode = u != null ? u.getEmployeeCode() : "N/A";
            String empName = u != null
                    ? ((u.getFirstName() != null ? u.getFirstName() : "") + " " + (u.getLastName() != null ? u.getLastName() : "")).trim()
                    : "Employee";
            String email = u != null ? u.getEmail() : null;
            String designation = u != null ? u.getDesignation() : null;

            String status = a.getStatus() != null ? a.getStatus() : (a.getReturnedAt() == null ? "ACTIVE" : "RETURNED");
            String eventType = "ACTIVE".equalsIgnoreCase(status) ? "DEVICE_ASSIGNED" : "DEVICE_RETURNED";
            String desc = "ACTIVE".equalsIgnoreCase(status) ? "Device currently assigned to employee" : "Device unassigned / returned to inventory";

            return new DeviceHistoryEventDto(
                    a.getAssignmentId(),
                    a.getAssignmentId(),
                    eventType,
                    a.getAssignedAt(),
                    a.getAssignedAt(),
                    a.getReturnedAt(),
                    status,
                    empCode,
                    empName,
                    email,
                    designation,
                    desc,
                    "IT Administrator"
            );
        }).toList();

        return new DeviceHistoryResponse(deviceId, content, Math.max(0, page), size > 0 ? size : 10, content.size());
    }

    // =========================================================
    // 9. EMPLOYEE ACCESSORIES
    // =========================================================
    @Transactional(readOnly = true)
    public EmployeeAccessoriesResponse getEmployeeAccessories(
            Long employeeId,
            String search,
            String type,
            String status,
            int page,
            int size) {

        authorizationService.validateEmployeeAccess(employeeId, "ACCESSORIES", "READ");
        User user = getUserOrThrow(employeeId);
        List<AccessoryAssignment> assignments = accessoryAssignmentRepository.findByUser_UserId(user.getUserId());

        List<EmployeeAccessoryDto> list = assignments.stream().map(a -> {
            Accessory acc = a.getAccessory();
            String name = acc != null ? (acc.getAccessoryName() != null ? acc.getAccessoryName() : acc.getProductName()) : "Accessory";
            String accType = acc != null ? (acc.getCategory() != null ? acc.getCategory().toUpperCase() : "PERIPHERAL") : "PERIPHERAL";
            String brand = acc != null ? acc.getBrand() : "Generic";
            String model = acc != null ? acc.getModel() : "Standard";

            LocalDate givenDate = a.getAssignedAt() != null ? a.getAssignedAt().toLocalDate() : LocalDate.now();
            LocalDate returnDate = a.getReturnedAt() != null ? a.getReturnedAt().toLocalDate() : null;

            return new EmployeeAccessoryDto(
                    a.getAssignmentId(),
                    acc != null ? acc.getAccessoryId() : null,
                    name,
                    "ACC-" + a.getAssignmentId(),
                    "SN-ACC-" + a.getAssignmentId(),
                    accType,
                    brand,
                    model,
                    givenDate,
                    returnDate,
                    a.getStatus() != null ? a.getStatus() : "ASSIGNED",
                    "GOOD"
            );
        }).toList();

        // Filters
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            list = list.stream().filter(item -> status.equalsIgnoreCase(item.assignmentStatus())).toList();
        }
        if (type != null && !type.isBlank() && !"ALL".equalsIgnoreCase(type)) {
            list = list.stream().filter(item -> type.equalsIgnoreCase(item.accessoryType())).toList();
        }
        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase().trim();
            list = list.stream().filter(item ->
                    (item.accessoryName() != null && item.accessoryName().toLowerCase().contains(q)) ||
                    (item.brand() != null && item.brand().toLowerCase().contains(q)) ||
                    (item.model() != null && item.model().toLowerCase().contains(q)) ||
                    (item.serialNumber() != null && item.serialNumber().toLowerCase().contains(q))
            ).toList();
        }

        int totalElements = list.size();
        int safePage = Math.max(0, page);
        int safeSize = size > 0 ? size : 10;
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);
        if (totalPages == 0) totalPages = 1;

        int fromIndex = safePage * safeSize;
        List<EmployeeAccessoryDto> paged = fromIndex >= totalElements ? Collections.emptyList() : list.subList(fromIndex, Math.min(fromIndex + safeSize, totalElements));

        return new EmployeeAccessoriesResponse(user.getUserId(), totalElements, paged, safePage, safeSize, totalPages);
    }

    // =========================================================
    // 10. EMPLOYEE SOFTWARE
    // =========================================================
    @Transactional(readOnly = true)
    public EmployeeSoftwareResponse getEmployeeSoftware(
            Long employeeId,
            String search,
            String publisher,
            String updateStatus,
            int page,
            int size) {

        authorizationService.validateEmployeeAccess(employeeId, "EMPLOYEES_DEVICES", "READ");
        User user = getUserOrThrow(employeeId);
        DeviceAssignment activeDa = deviceAssignmentRepository.findByUser_UserIdAndStatus(user.getUserId(), "ACTIVE").orElse(null);
        Device device = activeDa != null ? activeDa.getDevice() : deviceRepository.findByCurrentUserId(user.getUserId()).orElse(null);

        if (device == null) {
            return new EmployeeSoftwareResponse(user.getUserId(), null, 0, Collections.emptyList(), page, size, 1);
        }

        List<InstalledSoftware> softwareList = installedSoftwareRepository.findByDevice_DeviceId(device.getDeviceId());

        List<EmployeeSoftwareDto> dtos = softwareList.stream().map(sw -> new EmployeeSoftwareDto(
                sw.getSoftwareId(),
                sw.getSoftwareName(),
                sw.getVersion() != null ? sw.getVersion() : "1.0",
                sw.getPublisher() != null ? sw.getPublisher() : "Unknown",
                sw.getInstallDate(),
                sw.getInstallLocation() != null ? sw.getInstallLocation() : "C:\\Program Files",
                "x64",
                "UP_TO_DATE",
                sw.getLastSeenAt() != null ? sw.getLastSeenAt() : (sw.getDetectedAt() != null ? sw.getDetectedAt() : LocalDateTime.now())
        )).toList();

        // Filters
        if (publisher != null && !publisher.isBlank() && !"ALL".equalsIgnoreCase(publisher)) {
            dtos = dtos.stream().filter(s -> publisher.equalsIgnoreCase(s.publisher())).toList();
        }
        if (updateStatus != null && !updateStatus.isBlank() && !"ALL".equalsIgnoreCase(updateStatus)) {
            dtos = dtos.stream().filter(s -> updateStatus.equalsIgnoreCase(s.updateStatus())).toList();
        }
        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase().trim();
            dtos = dtos.stream().filter(s ->
                    (s.softwareName() != null && s.softwareName().toLowerCase().contains(q)) ||
                    (s.publisher() != null && s.publisher().toLowerCase().contains(q)) ||
                    (s.installPath() != null && s.installPath().toLowerCase().contains(q))
            ).toList();
        }

        int totalElements = dtos.size();
        int safePage = Math.max(0, page);
        int safeSize = size > 0 ? size : 10;
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);
        if (totalPages == 0) totalPages = 1;

        int fromIndex = safePage * safeSize;
        List<EmployeeSoftwareDto> paged = fromIndex >= totalElements ? Collections.emptyList() : dtos.subList(fromIndex, Math.min(fromIndex + safeSize, totalElements));

        return new EmployeeSoftwareResponse(user.getUserId(), device.getDeviceId(), totalElements, paged, safePage, safeSize, totalPages);
    }

    // =========================================================
    // 11. EMPLOYEE VULNERABILITIES
    // =========================================================
    @Transactional(readOnly = true)
    public EmployeeVulnerabilitiesResponse getEmployeeVulnerabilities(
            Long employeeId,
            String severity,
            String priority,
            String status,
            String search,
            int page,
            int size) {

        authorizationService.validateEmployeeAccess(employeeId, "NOTIFICATIONS_VULNERABILITIES", "READ");
        User user = getUserOrThrow(employeeId);
        DeviceAssignment activeDa = deviceAssignmentRepository.findByUser_UserIdAndStatus(user.getUserId(), "ACTIVE").orElse(null);
        Device device = activeDa != null ? activeDa.getDevice() : deviceRepository.findByCurrentUserId(user.getUserId()).orElse(null);

        if (device == null) {
            VulnerabilitySummaryDto emptySummary = new VulnerabilitySummaryDto(0, 0, 0, 0, 0);
            return new EmployeeVulnerabilitiesResponse(user.getUserId(), null, emptySummary, Collections.emptyList(), page, size, 0);
        }

        List<Vulnerability> allVulns = vulnerabilityRepository.findByDevice_DeviceId(device.getDeviceId());

        int total = allVulns.size();
        int critical = (int) allVulns.stream().filter(v -> "CRITICAL".equalsIgnoreCase(v.getSeverity())).count();
        int high = (int) allVulns.stream().filter(v -> "HIGH".equalsIgnoreCase(v.getSeverity())).count();
        int medium = (int) allVulns.stream().filter(v -> "MEDIUM".equalsIgnoreCase(v.getSeverity())).count();
        int low = (int) allVulns.stream().filter(v -> "LOW".equalsIgnoreCase(v.getSeverity())).count();

        VulnerabilitySummaryDto summary = new VulnerabilitySummaryDto(total, critical, high, medium, low);

        List<EmployeeVulnerabilityDto> list = allVulns.stream().map(v -> {
            String sev = v.getSeverity() != null ? v.getSeverity().toUpperCase() : "MEDIUM";
            String pri = "CRITICAL".equals(sev) ? "P1" : ("HIGH".equals(sev) ? "P2" : ("MEDIUM".equals(sev) ? "P3" : "P4"));
            Double score = "CRITICAL".equals(sev) ? 9.5 : ("HIGH".equals(sev) ? 8.2 : 5.4);

            return new EmployeeVulnerabilityDto(
                    v.getVulnerabilityId(),
                    v.getCveId() != null ? v.getCveId() : ("CVE-" + v.getVulnerabilityId()),
                    sev,
                    pri,
                    score,
                    v.getAffectedSoftware() != null ? v.getAffectedSoftware() : "System Package",
                    "Current",
                    v.getDescription() != null ? v.getDescription() : "Vendor security notice",
                    v.getDetectedAt() != null ? v.getDetectedAt() : LocalDateTime.now(),
                    v.getStatus() != null ? v.getStatus() : "PATCH_AVAILABLE",
                    "Upgrade to the latest security patch recommended by the vendor",
                    "IT Security Team"
            );
        }).toList();

        // Filters
        if (severity != null && !severity.isBlank() && !"ALL".equalsIgnoreCase(severity)) {
            list = list.stream().filter(v -> severity.equalsIgnoreCase(v.severity())).toList();
        }
        if (priority != null && !priority.isBlank() && !"ALL".equalsIgnoreCase(priority)) {
            list = list.stream().filter(v -> priority.equalsIgnoreCase(v.priority())).toList();
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            list = list.stream().filter(v -> status.equalsIgnoreCase(v.remediationStatus())).toList();
        }
        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase().trim();
            list = list.stream().filter(v ->
                    (v.cveId() != null && v.cveId().toLowerCase().contains(q)) ||
                    (v.affectedSoftware() != null && v.affectedSoftware().toLowerCase().contains(q)) ||
                    (v.description() != null && v.description().toLowerCase().contains(q))
            ).toList();
        }

        int totalElements = list.size();
        int safePage = Math.max(0, page);
        int safeSize = size > 0 ? size : 10;
        int fromIndex = safePage * safeSize;
        List<EmployeeVulnerabilityDto> paged = fromIndex >= totalElements ? Collections.emptyList() : list.subList(fromIndex, Math.min(fromIndex + safeSize, totalElements));

        return new EmployeeVulnerabilitiesResponse(user.getUserId(), device.getDeviceId(), summary, paged, safePage, safeSize, totalElements);
    }

    // =========================================================
    // 12. EMPLOYEE LICENSES
    // =========================================================
    @Transactional(readOnly = true)
    public EmployeeLicensesResponse getEmployeeLicenses(
            Long employeeId,
            String search,
            String status,
            int page,
            int size) {

        authorizationService.validateEmployeeAccess(employeeId, "LICENSE_MANAGEMENT", "READ");
        User user = getUserOrThrow(employeeId);
        List<LicenseAssignment> assignments = licenseAssignmentRepository.findByUser_UserId(user.getUserId());

        List<EmployeeLicenseDto> list = assignments.stream().map(la -> {
            License lic = la.getLicense();
            String name = lic != null ? (lic.getSoftwareName() != null ? lic.getSoftwareName() : lic.getLicenseName()) : "Software License";
            String vendor = lic != null ? (lic.getPublisher() != null ? lic.getPublisher() : "Vendor") : "Vendor";
            String type = lic != null ? (lic.getLicenseType() != null ? lic.getLicenseType() : "SUBSCRIPTION") : "SUBSCRIPTION";

            LocalDate assignedDate = la.getAssignedAt() != null ? la.getAssignedAt().toLocalDate() : LocalDate.now();
            LocalDate expiryDate = lic != null ? (lic.getExpiryDate() != null ? lic.getExpiryDate() : lic.getWarrantyEndDate()) : null;

            return new EmployeeLicenseDto(
                    la.getAssignmentId(),
                    lic != null ? lic.getLicenseId() : null,
                    name,
                    vendor,
                    type,
                    null, // Do not expose license keys
                    "SEAT-" + la.getAssignmentId(),
                    assignedDate,
                    expiryDate,
                    lic != null && lic.getRenewalType() != null ? lic.getRenewalType() : "AUTOMATIC",
                    "VENDOR_BILLING",
                    la.getStatus() != null ? la.getStatus() : "ACTIVE",
                    "ENTERPRISE"
            );
        }).toList();

        // Filters
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            list = list.stream().filter(l -> status.equalsIgnoreCase(l.status())).toList();
        }
        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase().trim();
            list = list.stream().filter(l ->
                    (l.softwareName() != null && l.softwareName().toLowerCase().contains(q)) ||
                    (l.vendor() != null && l.vendor().toLowerCase().contains(q)) ||
                    (l.licenseType() != null && l.licenseType().toLowerCase().contains(q))
            ).toList();
        }

        int totalElements = list.size();
        int safePage = Math.max(0, page);
        int safeSize = size > 0 ? size : 10;
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);
        if (totalPages == 0) totalPages = 1;

        int fromIndex = safePage * safeSize;
        List<EmployeeLicenseDto> paged = fromIndex >= totalElements ? Collections.emptyList() : list.subList(fromIndex, Math.min(fromIndex + safeSize, totalElements));

        return new EmployeeLicensesResponse(user.getUserId(), totalElements, paged, safePage, safeSize, totalPages);
    }

    // =========================================================
    // 13. REASSIGN / CHANGE DEVICE
    // =========================================================
    @Transactional
    public ReassignDeviceResponse reassignDevice(Long employeeId, ReassignDeviceRequest request) {
        authorizationService.validateEmployeeAccess(employeeId, "EMPLOYEES_DEVICES", "WRITE");
        User user = getUserOrThrow(employeeId);

        if ((request.serialNumber() == null || request.serialNumber().isBlank()) && request.deviceId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid serial number or device ID is required for reassignment");
        }

        // 1. Close current assignment if any
        DeviceAssignment currentAssignment = deviceAssignmentRepository.findByUser_UserIdAndStatus(user.getUserId(), "ACTIVE").orElse(null);
        Device previousDevice = currentAssignment != null ? currentAssignment.getDevice() : deviceRepository.findByCurrentUserId(user.getUserId()).orElse(null);

        if (currentAssignment != null) {
            currentAssignment.setStatus("RETURNED");
            currentAssignment.setReturnedAt(LocalDateTime.now());
            deviceAssignmentRepository.save(currentAssignment);
        }
        if (previousDevice != null) {
            previousDevice.setCurrentUserId(null);
            deviceRepository.save(previousDevice);
        }

        // 2. Find new device
        Device newDevice = null;
        if (request.serialNumber() != null && !request.serialNumber().isBlank()) {
            newDevice = deviceRepository.findBySerialNumberIgnoreCase(request.serialNumber().trim())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Device not found with serial number: " + request.serialNumber()));
        } else if (request.deviceId() != null) {
            newDevice = deviceRepository.findById(request.deviceId())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Device not found with ID: " + request.deviceId()));
        }

        if (newDevice == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Target device not found");
        }

        // Verify not assigned to someone else
        if (newDevice.getCurrentUserId() != null && !newDevice.getCurrentUserId().equals(user.getUserId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Device " + newDevice.getSerialNumber() + " is already assigned to another employee");
        }

        // Close any lingering active assignments for this new device
        deviceAssignmentRepository.findBySerialNumberIgnoreCaseAndStatus(newDevice.getSerialNumber(), "ACTIVE")
                .ifPresent(a -> {
                    a.setStatus("RETURNED");
                    a.setReturnedAt(LocalDateTime.now());
                    deviceAssignmentRepository.save(a);
                });

        // 3. Link new device
        newDevice.setCurrentUserId(user.getUserId());
        newDevice.setDeviceStatus("ACTIVE");
        newDevice = deviceRepository.save(newDevice);

        DeviceAssignment newAssignment = new DeviceAssignment();
        newAssignment.setDevice(newDevice);
        newAssignment.setUser(user);
        newAssignment.setSerialNumber(newDevice.getSerialNumber());
        newAssignment.setAssignedAt(LocalDateTime.now());
        newAssignment.setStatus("ACTIVE");
        deviceAssignmentRepository.save(newAssignment);

        DeviceMiniDto prevDto = previousDevice != null ? new DeviceMiniDto(previousDevice.getDeviceId(), previousDevice.getSerialNumber(), previousDevice.getDeviceStatus()) : null;
        DeviceMiniDto nextDto = new DeviceMiniDto(newDevice.getDeviceId(), newDevice.getSerialNumber(), newDevice.getDeviceStatus());

        return new ReassignDeviceResponse("Device reassigned successfully", user.getUserId(), prevDto, nextDto);
    }

    // =========================================================
    // 14. UNASSIGN DEVICE
    // =========================================================
    @Transactional
    public UnassignDeviceResponse unassignDevice(Long employeeId) {
        authorizationService.validateEmployeeAccess(employeeId, "EMPLOYEES_DEVICES", "WRITE");
        User user = getUserOrThrow(employeeId);

        List<DeviceAssignment> userActive = deviceAssignmentRepository.findByUser_UserId(user.getUserId())
                .stream().filter(a -> "ACTIVE".equalsIgnoreCase(a.getStatus())).toList();

        Long deviceId = null;
        LocalDateTime unassignedAt = LocalDateTime.now();

        for (DeviceAssignment a : userActive) {
            if (a.getDevice() != null) {
                deviceId = a.getDevice().getDeviceId();
            }
            a.setStatus("RETURNED");
            a.setReturnedAt(unassignedAt);
            deviceAssignmentRepository.save(a);
        }

        deviceRepository.findByCurrentUserId(user.getUserId()).ifPresent(d -> {
            d.setCurrentUserId(null);
            deviceRepository.save(d);
        });

        return new UnassignDeviceResponse("Device unassigned successfully", user.getUserId(), deviceId, "UNASSIGNED", unassignedAt);
    }

    // =========================================================
    // HELPER
    // =========================================================
    private User getUserOrThrow(Long employeeId) {
        return userRepository.findById(employeeId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Employee not found with ID: " + employeeId));
    }

    private Comparator<EmployeeSummaryDto> buildEmployeeSortComparator(
            String sortBy,
            String sortDir,
            Map<Long, LocalDateTime> createdAtByUserId) {
        boolean desc = "desc".equalsIgnoreCase(sortDir);
        String key = sortBy != null ? sortBy.trim().toLowerCase(Locale.ROOT) : "employeecode";

        Comparator<EmployeeSummaryDto> base = switch (key) {
            case "createdat" -> comparingNullsLast(
                    e -> createdAtByUserId.get(e.employeeId()),
                    Comparator.naturalOrder(),
                    desc);
            case "firstname" -> comparingNullsLast(
                    e -> normalizeBlank(e.firstName()),
                    String.CASE_INSENSITIVE_ORDER,
                    desc);
            case "fullname", "employeename" -> comparingNullsLast(
                    e -> normalizeBlank(e.fullName()),
                    String.CASE_INSENSITIVE_ORDER,
                    desc);
            case "email" -> comparingNullsLast(
                    e -> normalizeBlank(e.email()),
                    String.CASE_INSENSITIVE_ORDER,
                    desc);
            case "role", "designation" -> comparingNullsLast(
                    e -> normalizeBlank(
                            e.designation() != null && !e.designation().isBlank() ? e.designation() : e.role()),
                    String.CASE_INSENSITIVE_ORDER,
                    desc);
            case "reportingmanagername", "reportingmanager" -> comparingNullsLast(
                    e -> normalizeBlank(e.reportingManagerName()),
                    String.CASE_INSENSITIVE_ORDER,
                    desc);
            case "serialnumber", "deviceid" -> comparingNullsLast(
                    e -> e.device() != null ? normalizeBlank(e.device().serialNumber()) : null,
                    EmployeeService::compareAlphaNumeric,
                    desc);
            case "devicename" -> comparingNullsLast(
                    e -> e.device() != null ? normalizeBlank(e.device().deviceName()) : null,
                    String.CASE_INSENSITIVE_ORDER,
                    desc);
            case "devicestatus" -> comparingNullsLast(
                    EmployeeService::resolveDisplayedDeviceStatus,
                    String.CASE_INSENSITIVE_ORDER,
                    desc);
            case "warrantydate", "warrantyexpirydate" -> comparingNullsLast(
                    e -> e.device() != null ? e.device().warrantyExpiryDate() : null,
                    Comparator.naturalOrder(),
                    desc);
            case "status", "accountstatus" -> comparingNullsLast(
                    e -> normalizeBlank(e.status()),
                    String.CASE_INSENSITIVE_ORDER,
                    desc);
            default -> comparingNullsLast(
                    e -> normalizeBlank(e.employeeCode()),
                    EmployeeService::compareAlphaNumeric,
                    desc);
        };

        // Deterministic tie-breaker on employeeId
        return base.thenComparing(
                EmployeeSummaryDto::employeeId,
                Comparator.nullsLast(Comparator.naturalOrder()));
    }

    private static <T, V> Comparator<T> comparingNullsLast(
            java.util.function.Function<T, V> extractor,
            Comparator<? super V> valueComparator,
            boolean desc) {
        return (a, b) -> {
            V va = extractor.apply(a);
            V vb = extractor.apply(b);
            if (va == null && vb == null) return 0;
            if (va == null) return 1;
            if (vb == null) return -1;
            int cmp = valueComparator.compare(va, vb);
            return desc ? -cmp : cmp;
        };
    }

    private static String normalizeBlank(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static String resolveDisplayedDeviceStatus(EmployeeSummaryDto e) {
        if (e.device() == null) {
            return "Unassigned";
        }
        if (e.device().connectionStatus() != null && !e.device().connectionStatus().isBlank()) {
            return e.device().connectionStatus();
        }
        if (e.device().deviceStatus() != null && !e.device().deviceStatus().isBlank()) {
            return e.device().deviceStatus();
        }
        return "Assigned";
    }

    private static int compareAlphaNumeric(String a, String b) {
        int ia = 0, ib = 0;
        int la = a.length(), lb = b.length();
        while (ia < la && ib < lb) {
            char ca = a.charAt(ia);
            char cb = b.charAt(ib);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int sa = ia, sb = ib;
                while (ia < la && Character.isDigit(a.charAt(ia))) ia++;
                while (ib < lb && Character.isDigit(b.charAt(ib))) ib++;
                String na = a.substring(sa, ia).replaceFirst("^0+(?!$)", "");
                String nb = b.substring(sb, ib).replaceFirst("^0+(?!$)", "");
                if (na.length() != nb.length()) {
                    return Integer.compare(na.length(), nb.length());
                }
                int cmp = na.compareTo(nb);
                if (cmp != 0) return cmp;
            } else {
                int cmp = Character.compare(Character.toLowerCase(ca), Character.toLowerCase(cb));
                if (cmp != 0) return cmp;
                ia++;
                ib++;
            }
        }
        return Integer.compare(la - ia, lb - ib);
    }
}
