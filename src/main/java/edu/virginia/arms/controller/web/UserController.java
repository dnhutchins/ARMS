package edu.virginia.arms.controller.web;

import edu.virginia.arms.dto.request.PasswordResetForm;
import edu.virginia.arms.entity.User;
import edu.virginia.arms.entity.enums.UserRole;
import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.service.UserService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Controller
@RequestMapping("/admin/users")
public class UserController {

    private final UserService userService;

    private final edu.virginia.arms.security.sso.SsoRegistrations ssoRegistrations;

    public UserController(UserService userService,
                          edu.virginia.arms.security.sso.SsoRegistrations ssoRegistrations) {
        this.userService = userService;
        this.ssoRegistrations = ssoRegistrations;
    }

    /**
     * List all active users with optional search and pagination.
     */
    @GetMapping
    public String listUsers(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model) {

        Pageable pageable = PageRequest.of(page, size, Sort.by("displayName", "username"));
        Page<User> users;

        if (search != null && !search.isBlank()) {
            users = userService.searchUsers(search, pageable);
        } else {
            users = userService.listAllActiveUsers(pageable);
        }

        model.addAttribute("users", users);
        model.addAttribute("search", search);
        model.addAttribute("currentPage", "admin-users");
        model.addAttribute("pageTitle", "Users");
        return "admin/users";
    }

    /**
     * Show the create-user form.
     */
    @GetMapping("/new")
    public String showCreateForm(Model model) {
        // Add synthetic BindingResult so #fields.hasErrors() works for any field name on GET
        User emptyUser = new User();
        BeanPropertyBindingResult emptyResult = new BeanPropertyBindingResult(emptyUser, "user");
        model.addAttribute("user", emptyUser);
        model.addAttribute("username", emptyUser);
        model.addAttribute(emptyResult);
        model.addAttribute("currentPage", "admin-users");
        model.addAttribute("pageTitle", "Create User");
        return "admin/user-form";
    }

    /**
     * Handle user creation.
     */
    @PostMapping
    public String createUser(@Valid User user, BindingResult result,
                              RedirectAttributes redirectAttributes) {

        if (result.hasErrors()) {
            return "admin/user-form";
        }

        // Manual validation for form-specific constraints (not on JPA entity)
        if (user.getPassword() == null || user.getPassword().isBlank()) {
            result.rejectValue("password", "error.required", "Password is required");
        } else if (user.getPassword().length() < 4) {
            result.rejectValue("password", "error.password.length", "Password must be at least 4 characters");
        }

        if (user.getRoles() == null || user.getRoles().isEmpty()) {
            result.rejectValue("roles", "error.user.roles", "At least one role is required");
        }

        if (result.hasErrors()) {
            return "admin/user-form";
        }

        try {
            Set<UserRole> roles = new HashSet<>(user.getRoles());
            userService.createUser(user.getUsername(), user.getDisplayName(), user.getEmail(),
                    user.getSarmIdentifier(), user.getPassword(), roles);
            redirectAttributes.addFlashAttribute("message", "User " + user.getDisplayName() + " created successfully");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/admin/users/new";
        }

        return "redirect:/admin/users";
    }

    /**
     * Show the edit-user form.
     */
    @GetMapping("/{id}/edit")
    public String showEditForm(@PathVariable UUID id, Model model) {
        User user = userService.getUserById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));
        BeanPropertyBindingResult emptyResult = new BeanPropertyBindingResult(user, "user");
        model.addAttribute("user", user);
        model.addAttribute("username", user);
        model.addAttribute(emptyResult);
        model.addAttribute("currentPage", "admin-users");
        var authSources = ssoRegistrations.activeProviders();
        model.addAttribute("authSources", authSources);
        // Keep a provider that has since been switched off selectable, so saving the form
        // does not quietly turn the user into a local account.
        model.addAttribute("authSourceInactive", user.getAuthSourceId() != null
                && authSources.stream().noneMatch(source -> source.getId().equals(user.getAuthSourceId())));
        model.addAttribute("pageTitle", "Edit User");
        return "admin/user-form";
    }

    /**
     * Handle user update (PUT via hidden field).
     */
    @PutMapping("/{id}")
    public String updateUser(@PathVariable UUID id,
                              @Valid User user, BindingResult result,
                              RedirectAttributes redirectAttributes) {

        if (result.hasErrors()) {
            return "admin/user-form";
        }

        // Manual validation for form-specific constraints
        if (user.getRoles() == null || user.getRoles().isEmpty()) {
            result.rejectValue("roles", "error.user.roles", "At least one role is required");
        }

        if (result.hasErrors()) {
            return "admin/user-form";
        }

        Set<UserRole> roles = new HashSet<>(user.getRoles());

        try {
            userService.updateUser(id, user.getDisplayName(), user.getEmail(), user.getSarmIdentifier(),
                    roles, user.getEnabled());
            userService.setAuthSource(id, user.getAuthSourceId());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/admin/users/" + id + "/edit";
        }

        redirectAttributes.addFlashAttribute("message", "User " + user.getDisplayName() + " updated successfully");
        return "redirect:/admin/users";
    }

    /**
     * Reset a user's password.
     */
    @PostMapping("/{id}/password")
    public String resetPassword(@PathVariable UUID id,
                                 @Valid PasswordResetForm form,
                                 BindingResult result,
                                 RedirectAttributes redirectAttributes) {

        if (!form.getNewPassword().equals(form.getConfirmPassword())) {
            result.rejectValue("confirmPassword", "error.password.match", "Passwords do not match");
        }

        if (result.hasErrors()) {
            User u = userService.getUserById(id).orElseThrow();
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.form", result);
            redirectAttributes.addFlashAttribute("form", form);
            redirectAttributes.addFlashAttribute("user", u);
            redirectAttributes.addFlashAttribute("username", u);
            return "redirect:/admin/users/" + id + "/edit";
        }

        userService.resetPassword(id, form.getNewPassword());
        redirectAttributes.addFlashAttribute("message", "Password reset successfully");
        return "redirect:/admin/users";
    }

    /**
     * Toggle user enabled/disabled status.
     */
    @PostMapping("/{id}/toggle")
    public String toggleEnabled(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        userService.toggleEnabled(id);
        redirectAttributes.addFlashAttribute("message", "User status updated");
        return "redirect:/admin/users";
    }

    /**
     * Soft-delete a user.
     */
    @DeleteMapping("/{id}")
    @ResponseBody
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void softDeleteUser(@PathVariable UUID id) {
        userService.softDeleteUser(id);
    }

}
