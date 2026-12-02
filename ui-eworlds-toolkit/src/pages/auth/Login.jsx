import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { Card, CardContent, Typography, Alert } from "eworldes-ui-toolkit-v1.1.0";
import Button from "../../components/common/Button";
import { useAuth } from "../../hooks/useAuth";

export default function Login() {
  const { login, error: globalError, fieldErrors: contextFieldErrors } = useAuth();
  const navigate = useNavigate();

  const [formData, setFormData] = useState({
    email: "",
    password: "",
  });

  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [localError, setLocalError] = useState("");
  const [localFieldErrors, setLocalFieldErrors] = useState({});

  const handleChange = (e) => {
    const { name, value } = e.target;
    setFormData((prev) => ({
      ...prev,
      [name]: value,
    }));

    if (localFieldErrors[name]) {
      setLocalFieldErrors((prev) => ({
        ...prev,
        [name]: "",
      }));
    }
    if (localError) {
      setLocalError("");
    }
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setLocalError("");
    setLocalFieldErrors({});

    const errors = {};
    if (!formData.email.trim()) {
      errors.email = "Please enter a valid email address";
    }
    if (!formData.password) {
      errors.password = "Password is required";
    }

    if (Object.keys(errors).length > 0) {
      setLocalFieldErrors(errors);
      setLocalError("Please correct the highlighted fields");
      return;
    }

    setSubmitting(true);
    try {
      const result = await login(formData.email.trim(), formData.password);

      if (result.success) {
        if (result.passwordChangeRequired) {
          navigate("/reset-password", {
            state: {
              email: formData.email.trim(),
              initialPassword: formData.password,
              message: "Please set a new secure password for your account to continue.",
            },
            replace: true,
          });
        } else {
          navigate("/dashboard", { replace: true });
        }
      } else {
        setLocalError(result.message || "Invalid email or password");
        if (result.errors) {
          setLocalFieldErrors(result.errors);
        }
      }
    } finally {
      setSubmitting(false);
    }
  };

  const activeError = localError || globalError;
  const activeFieldErrors = { ...contextFieldErrors, ...localFieldErrors };

  return (
    <div className="min-h-screen w-full flex flex-col justify-center items-center bg-[#FAFAFA] p-4 sm:p-6">
      <div className="w-full max-w-[420px]">
        {/* Brand Header */}
        <div className="flex flex-col items-center justify-center mb-6 text-center">
          <img
            src="/ITMATRIX_logo.png"
            alt="ITMATRIX Logo"
            className="h-12 sm:h-14 w-auto object-contain mb-3"
          />
          <Typography
            variant="h5"
            sx={{
              fontWeight: 700,
              color: "#1C252E",
              fontSize: "1.25rem",
              mb: 0.5,
            }}
          >
            Sign In
          </Typography>
          <Typography
            variant="body2"
            sx={{
              color: "#637381",
              fontSize: "0.875rem",
            }}
          >
            Welcome back! Enter your credentials to access your account.
          </Typography>
        </div>

        {/* Login Card */}
        <Card
          sx={{
            backgroundColor: "#FFFFFF",
            border: "1px solid #E5E7EB",
            borderRadius: "12px",
            boxShadow: "0 1px 3px 0 rgba(0, 0, 0, 0.05)",
          }}
        >
          <CardContent sx={{ p: { xs: 3, sm: 4 }, "&:last-child": { pb: { xs: 3, sm: 4 } } }}>
            {/* Form-level Error Alert */}
            {activeError && (
              <Alert
                severity="error"
                sx={{
                  mb: 3,
                  borderRadius: "8px",
                  fontSize: "0.8125rem",
                  "& .MuiAlert-message": {
                    fontWeight: 500,
                  },
                }}
              >
                {activeError}
              </Alert>
            )}

            <form onSubmit={handleSubmit} noValidate className="flex flex-col gap-4">
              {/* Email Field */}
              <div className="flex flex-col gap-1.5 w-full text-left">
                <label className="text-xs font-semibold text-[#1C252E]" htmlFor="email-input">
                  Email Address
                </label>
                <input
                  id="email-input"
                  name="email"
                  type="email"
                  autoComplete="email"
                  placeholder="admin@example.com"
                  value={formData.email}
                  onChange={handleChange}
                  disabled={submitting}
                  className={`w-full rounded-lg border px-3.5 py-2.5 text-xs text-[#1C252E] placeholder-[#637381] transition-all focus:outline-none focus:ring-2 ${
                    activeFieldErrors.email
                      ? "border-[#C62828] bg-[#FDE8E8]/20 focus:border-[#C62828] focus:ring-[#C62828]/20"
                      : "border-[#E5E7EB] bg-white focus:border-[#0065BD] focus:ring-[#0065BD]/20"
                  }`}
                />
                {activeFieldErrors.email && (
                  <span className="text-[11px] font-medium text-[#C62828] mt-0.5">
                    {activeFieldErrors.email}
                  </span>
                )}
              </div>

              {/* Password Field */}
              <div className="flex flex-col gap-1.5 w-full text-left">
                <div className="flex items-center justify-between">
                  <label className="text-xs font-semibold text-[#1C252E]" htmlFor="password-input">
                    Password
                  </label>
                </div>
                <div className="relative">
                  <input
                    id="password-input"
                    name="password"
                    type={showPassword ? "text" : "password"}
                    autoComplete="current-password"
                    placeholder="Enter your password"
                    value={formData.password}
                    onChange={handleChange}
                    disabled={submitting}
                    className={`w-full rounded-lg border px-3.5 py-2.5 pr-10 text-xs text-[#1C252E] placeholder-[#637381] transition-all focus:outline-none focus:ring-2 ${
                      activeFieldErrors.password
                        ? "border-[#C62828] bg-[#FDE8E8]/20 focus:border-[#C62828] focus:ring-[#C62828]/20"
                        : "border-[#E5E7EB] bg-white focus:border-[#0065BD] focus:ring-[#0065BD]/20"
                    }`}
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword((prev) => !prev)}
                    className="absolute right-3 top-1/2 -translate-y-1/2 text-[#637381] hover:text-[#1C252E] transition-colors focus:outline-none cursor-pointer"
                    aria-label={showPassword ? "Hide password" : "Show password"}
                  >
                    {showPassword ? (
                      <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                        <path d="M17.94 17.94A10.07 10.07 0 0 1 12 20c-7 0-11-8-11-8a18.45 18.45 0 0 1 5.06-5.94M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 8 11 8a18.5 18.5 0 0 1-2.16 3.19m-6.72-1.07a3 3 0 1 1-4.24-4.24" />
                        <line x1="1" y1="1" x2="23" y2="23" />
                      </svg>
                    ) : (
                      <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                        <path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z" />
                        <circle cx="12" cy="12" r="3" />
                      </svg>
                    )}
                  </button>
                </div>
                {activeFieldErrors.password && (
                  <span className="text-[11px] font-medium text-[#C62828] mt-0.5">
                    {activeFieldErrors.password}
                  </span>
                )}
              </div>

              {/* Submit Button */}
              <Button
                type="submit"
                variant="primary"
                size="lg"
                isLoading={submitting}
                disabled={submitting}
                className="mt-2 w-full !rounded-lg !py-2.5 !text-xs !font-bold"
                sx={{
                  width: "100%",
                  borderRadius: "8px",
                  py: 1.25,
                  fontSize: "0.8125rem",
                  fontWeight: 700,
                  textTransform: "none",
                  backgroundColor: "#0065BD",
                  "&:hover": {
                    backgroundColor: "#005494",
                  },
                }}
              >
                Sign In
              </Button>
            </form>
          </CardContent>
        </Card>

        {/* Footer info */}
        <div className="mt-6 text-center">
          <Typography variant="caption" sx={{ color: "#637381", fontSize: "0.75rem" }}>
            IT Asset Management System • eWorld Enterprise Solutions
          </Typography>
        </div>
      </div>
    </div>
  );
}
