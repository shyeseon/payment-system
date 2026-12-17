package com.reservepay.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 브라우저의 navigator.credentials.create() 결과. 값은 모두 base64url.
 * publicKey와 algorithm은 response.getPublicKey(), getPublicKeyAlgorithm()
 */
public record PasskeyRegisterRequest(@NotBlank @Size(max = 1400) String credentialId,
                                     @NotBlank @Size(max = 4000) String clientDataJson,
                                     @NotBlank @Size(max = 8000) String authenticatorData,
                                     @NotBlank @Size(max = 2000) String publicKey,
                                     int algorithm,
                                     @NotBlank @Size(max = 100) String label) {}
