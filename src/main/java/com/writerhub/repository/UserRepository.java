
package com.writerhub.repository;

import com.writerhub.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, String> {
    Optional<User> findByUsernameNormalized(String usernameNormalized);
    Optional<User> findByEmail(String email);
    boolean existsByUsernameNormalized(String usernameNormalized);
    boolean existsByEmail(String email);
}
