package com.aigo.platform.user;

import com.aigo.platform.common.ApiResponse;
import com.aigo.platform.security.JwtService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository users;
    private final PasswordEncoder enc;
    private final JwtService jwt;

    public AuthController(UserRepository u, PasswordEncoder e, JwtService j) {
        users = u;
        enc = e;
        jwt = j;
    }

    public record Register(
            @NotBlank @Size(min = 3, max = 64) String username,
            @NotBlank @Email String email,
            @NotBlank @Size(min = 8, max = 72) String password
    ) {}

    public record Login(
            @NotBlank String username,
            @NotBlank String password
    ) {}

    @PostMapping("/register")
    public ResponseEntity<?> register(@Valid @RequestBody Register r) {
        if (users.existsByUsername(r.username()))
            return ResponseEntity.badRequest().body(ApiResponse.error("用户名已存在"));
        if (users.existsByEmail(r.email()))
            return ResponseEntity.badRequest().body(ApiResponse.error("邮箱已注册"));

        SysUser u = new SysUser();
        u.setUsername(r.username());
        u.setEmail(r.email());
        u.setPasswordHash(enc.encode(r.password()));
        users.save(u);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(Map.of(
                        "token", jwt.create(u.getUsername()),
                        "username", u.getUsername()
                )));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody Login r) {
        return users.findByUsername(r.username())
                .filter(u -> enc.matches(r.password(), u.getPasswordHash()))
                .<ResponseEntity<?>>map(u -> ResponseEntity.ok(ApiResponse.ok(Map.of(
                        "token", jwt.create(u.getUsername()),
                        "username", u.getUsername()
                ))))
                .orElseGet(() -> ResponseEntity.status(401)
                        .body(ApiResponse.error("用户名或密码错误")));
    }
}