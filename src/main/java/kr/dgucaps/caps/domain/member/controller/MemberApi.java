package kr.dgucaps.caps.domain.member.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kr.dgucaps.caps.domain.member.dto.request.UpdateMemberRequest;
import kr.dgucaps.caps.domain.member.dto.response.MemberInfoResponse;
import kr.dgucaps.caps.global.annotation.Auth;
import kr.dgucaps.caps.global.common.SuccessResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

@Tag(name = "Member", description = "회원 API")
public interface MemberApi {

    @Operation(
            summary = "내 정보 조회",
            description = "내 정보를 조회합니다."
    )
    @ApiResponse(responseCode = "200", description = "내 정보 조회 성공",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = MemberInfoResponse.class))
    )
    ResponseEntity<SuccessResponse<?>> getMemberInfo(Long memberId);

    @Operation(
            summary = "회원 정보 번호 조회",
            description = "회원 번호로 조회합니다. 개인정보 보호를 위해 본인 또는 운영진만 조회할 수 있습니다."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "회원 정보 조회 성공",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = MemberInfoResponse.class))),
            @ApiResponse(responseCode = "403", description = "본인 또는 운영진이 아닌 경우"),
            @ApiResponse(responseCode = "404", description = "회원이 존재하지 않음")
    })
    ResponseEntity<SuccessResponse<?>> getOtherMemberInfo(@Auth Long requesterId,
                                                          @PathVariable("memberId") Long memberId);

    @Operation(
            summary = "내 정보 수정",
            description = "수정이 필요하지 않은 필드는 null로 요청하면 됩니다.  \n" +
                    "(body에 포함하지 않음)"
    )
    @ApiResponse(responseCode = "200", description = "내 정보 수정 성공",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = MemberInfoResponse.class))
    )
    ResponseEntity<SuccessResponse<?>> updateMember(Long memberId,
                                                    @Valid @RequestBody UpdateMemberRequest request);
}
