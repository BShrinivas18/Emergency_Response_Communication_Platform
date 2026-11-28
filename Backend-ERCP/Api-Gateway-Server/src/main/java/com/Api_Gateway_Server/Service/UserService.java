package com.Api_Gateway_Server.Service;

import com.Api_Gateway_Server.Model.User;
import com.Api_Gateway_Server.Repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class UserService implements UserCrudService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Override
    public User saveUser(User user) {
        String encodedPassword = passwordEncoder.encode(user.getPassword());
        user.setPassword(encodedPassword);

        return userRepository.save(user);
    }
    @org.springframework.transaction.annotation.Transactional
    public String resetResponderPassword(String username) {
        var user = userRepository.findByUsername(username).orElseThrow(() ->
                new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        if (user.getRole() != com.Api_Gateway_Server.Model.Enums.Role.RESPONDER)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        byte[] bytes = new byte[24];
        new java.security.SecureRandom().nextBytes(bytes);
        String password = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        userRepository.rotatePassword(user.getId(), passwordEncoder.encode(password));
        return password;
    }

    public User findByUsername(String username){
        return userRepository.findByUsername(username).orElse(null);
    }

    public Long getIdByUsername(String username){
        User user = userRepository.getIdByUsername(username);
        return user.getId();

    }
}
