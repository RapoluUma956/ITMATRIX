package com.assetmanagement.backend.repository;

import com.assetmanagement.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmployeeCode(String employeeCode);

    Optional<User> findByEmail(String email);

    boolean existsByEmployeeCode(String employeeCode);

    boolean existsByEmail(String email);

    List<User> findByUserIdIn(Collection<Long> userIds);

    List<User> findByReportingManager_UserId(Long reportingManagerId);

    List<User> findByReportingManager(User reportingManager);

    long countByReportingManager_UserId(Long reportingManagerId);

    boolean existsByReportingManager_UserId(Long reportingManagerId);

    @Query("SELECT u FROM User u LEFT JOIN FETCH u.reportingManager WHERE u.userId = :userId")
    Optional<User> findByIdWithReportingManager(@Param("userId") Long userId);

    @Modifying
    @Query("UPDATE User u SET u.reportingManager = null WHERE u.reportingManager.userId = :managerId")
    int clearReportingManagerByManagerId(@Param("managerId") Long managerId);
}
