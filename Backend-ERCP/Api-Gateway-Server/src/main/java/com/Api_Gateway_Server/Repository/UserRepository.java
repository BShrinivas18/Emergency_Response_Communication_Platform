package com.Api_Gateway_Server.Repository;

import com.Api_Gateway_Server.Model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User,Long> {
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update User u set u.password=:hash, u.credentialRevision=coalesce(u.credentialRevision,0)+1 where u.id=:id")
    int rotatePassword(Long id, String hash);

    public Optional<User> findByUsername(String username);

    User getIdByUsername(String username);

}
