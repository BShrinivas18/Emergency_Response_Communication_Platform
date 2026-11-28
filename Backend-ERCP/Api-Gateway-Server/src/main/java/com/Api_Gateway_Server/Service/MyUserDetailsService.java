package com.Api_Gateway_Server.Service;

import com.Api_Gateway_Server.Model.User;
import com.Api_Gateway_Server.Model.UserPrincipal;
import com.Api_Gateway_Server.Repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class MyUserDetailsService implements org.springframework.security.core.userdetails.UserDetailsService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private com.Api_Gateway_Server.FeignClient.ResponderFeignClient responders;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = userRepository.findByUsername(username).orElseThrow(()->new UsernameNotFoundException("User not found"));
        if (user.getRole() == com.Api_Gateway_Server.Model.Enums.Role.RESPONDER) {
            var profile = responders.getResponderByUsername(username);
            if (profile == null || profile.getResponderId() <= 0) throw new UsernameNotFoundException("Inactive responder");
        }
        return new UserPrincipal(user);
    }
}
