package com.moredr.reviewcheck.interview;

import com.moredr.reviewcheck.github.RepoFetchException;
import com.moredr.reviewcheck.invite.InviteCodeService;
import com.moredr.reviewcheck.invite.InviteException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class InterviewController {

    private final InterviewService interviewService;
    private final InviteCodeService inviteCodeService;

    public InterviewController(InterviewService interviewService, InviteCodeService inviteCodeService) {
        this.interviewService = interviewService;
        this.inviteCodeService = inviteCodeService;
    }

    @GetMapping("/")
    public String home() {
        return "index";
    }

    /** 1단계: 이메일을 받아 인증 코드를 메일로 보낸다. */
    @PostMapping("/code")
    public String sendCode(@RequestParam("email") String email,
                           HttpServletRequest request, Model model) {
        model.addAttribute("email", email);
        try {
            inviteCodeService.sendCode(email, request.getRemoteAddr());
            model.addAttribute("codeSent", true);
            model.addAttribute("notice", "인증 코드를 메일로 보냈어요. 메일함(스팸함 포함)을 확인해 주세요.");
        } catch (InviteException e) {
            model.addAttribute("error", e.getMessage());
        }
        return "index";
    }

    /** 2단계: 이메일 + 인증 코드 + 레포 링크로 면접을 시작한다. */
    @PostMapping("/interview")
    public String start(@RequestParam("email") String email,
                        @RequestParam("code") String code,
                        @RequestParam("repoUrl") String repoUrl,
                        HttpServletRequest request, Model model) {
        try {
            InterviewSession session = interviewService.start(repoUrl, request.getRemoteAddr(), email, code);
            return "redirect:/interview/" + session.getId();
        } catch (RepoFetchException | InterviewException | InviteException e) {
            model.addAttribute("error", e.getMessage());
            model.addAttribute("email", email);
            model.addAttribute("codeSent", true);
            model.addAttribute("repoUrl", repoUrl);
            return "index";
        }
    }

    @GetMapping("/interview/{id}")
    public String view(@PathVariable String id, Model model, RedirectAttributes redirect) {
        return interviewService.find(id)
                .map(session -> {
                    model.addAttribute("interview", session);
                    return "interview";
                })
                .orElseGet(() -> {
                    redirect.addFlashAttribute("error", "면접을 찾을 수 없어요. 서버를 다시 켜면 기록이 사라져요.");
                    return "redirect:/";
                });
    }

    @PostMapping("/interview/{id}/answer")
    public String answer(@PathVariable String id, @RequestParam("answer") String answer,
                         RedirectAttributes redirect) {
        try {
            interviewService.answer(id, answer);
        } catch (InterviewException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            redirect.addFlashAttribute("draft", answer);
        }
        return "redirect:/interview/" + id;
    }
}
