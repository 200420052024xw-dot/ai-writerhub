
package com.writerhub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegisterRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 24, message = "用户名长度必须在3-24之间")
    private String username;

    @NotBlank(message = "昵称不能为空")
    @Size(min = 1, max = 32, message = "昵称长度必须在1-32之间")
    private String nickname;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 128, message = "密码长度必须在6-128之间")
    private String password;

    private String email;
}
