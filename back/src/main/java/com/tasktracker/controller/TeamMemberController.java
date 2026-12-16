package com.tasktracker.controller;

import com.tasktracker.dto.MemberUsageDTO;
import com.tasktracker.dto.TeamMemberDTO;
import com.tasktracker.dto.TeamMemberRequest;
import com.tasktracker.service.TeamBulkLoadService;
import com.tasktracker.service.TeamMemberService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/members")
@RequiredArgsConstructor
public class TeamMemberController {

    private final TeamMemberService memberService;
    private final TeamBulkLoadService bulkLoad;

    @GetMapping("/import/template")
    public ResponseEntity<byte[]> importTemplate() throws IOException {
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"plantilla-equipo.xlsx\"")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(bulkLoad.template());
    }

    @PostMapping(value = "/import/preview", consumes = "multipart/form-data")
    public TeamBulkLoadService.Preview importPreview(@RequestParam("file") MultipartFile file) {
        return bulkLoad.preview(file);
    }

    @PostMapping(value = "/import/apply", consumes = "multipart/form-data")
    public TeamBulkLoadService.Result importApply(@RequestParam("file") MultipartFile file,
            @RequestParam(value = "skipInvalid", defaultValue = "false") boolean skipInvalid,
            @RequestParam(value = "addToRoster", defaultValue = "false") boolean addToRoster) {
        return bulkLoad.apply(file, skipInvalid, addToRoster);
    }

    @GetMapping
    public List<TeamMemberDTO> getAll() {
        return memberService.findAll();
    }

    @GetMapping("/{id}")
    public TeamMemberDTO getById(@PathVariable Long id) {
        return memberService.findById(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TeamMemberDTO create(@Valid @RequestBody TeamMemberRequest req) {
        return memberService.create(req);
    }

    @PutMapping("/{id}")
    public TeamMemberDTO update(@PathVariable Long id, @Valid @RequestBody TeamMemberRequest req) {
        return memberService.update(id, req);
    }

    @GetMapping("/{id}/usage")
    public MemberUsageDTO usage(@PathVariable Long id) {
        return memberService.usage(id);
    }

    public record Deactivation(Long reassignTo, boolean endAssignments) {}

    @PostMapping("/{id}/deactivate")
    public TeamMemberDTO deactivate(@PathVariable Long id, @RequestBody Deactivation req) {
        return memberService.deactivate(id, req.reassignTo(), req.endAssignments());
    }

    @PostMapping("/{id}/reactivate")
    public TeamMemberDTO reactivate(@PathVariable Long id) {
        return memberService.reactivate(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        memberService.delete(id);
    }
}
