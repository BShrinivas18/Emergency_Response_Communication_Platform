package com.Api_Gateway_Server.Model;

import com.Api_Gateway_Server.Model.Enums.Role;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column( nullable = false)
    private String username;

    @Column(nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    private Role role;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer credentialRevision;

    public User(Long id, String username, String password, Role role) {
        this.id = id; this.username = username; this.password = password; this.role = role;
    }
    public int currentRevision() { return credentialRevision == null ? 0 : credentialRevision; }
}
