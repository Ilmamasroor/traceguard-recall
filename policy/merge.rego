package traceguard.merge

import rego.v1

# Paths where code written with untrusted context needs a person to review it.
sensitive_patterns := [
	`(?i)(^|/)(auth|security|login|session|crypto|payment)`,
	`(?i)(auth|security|login|password|token|permission)[^/]*\.[a-z]+$`,
	`^\.github/workflows/`,
	`(?i)(^|/)(dockerfile|pom\.xml|package\.json|build\.gradle(\.kts)?)$`,
]

sensitive_files contains file if {
	some file in input.files
	some pattern in sensitive_patterns
	regex.match(pattern, file)
}

flagged contains item.locator if {
	some item in input.untrusted_context
	item.flagged
}

needs_review if {
	count(input.untrusted_context) > 0
	count(sensitive_files) > 0
}

default decision := {"state": "success", "reasons": []}

# A source already flagged as malicious blocks the merge, even with an approval.
decision := {"state": "failure", "reasons": [msg]} if {
	count(flagged) > 0
	msg := sprintf("Built with a source flagged as malicious: %s", [concat(", ", sort(flagged))])
} else := {"state": "failure", "reasons": [msg]} if {
	needs_review
	not input.approved
	msg := sprintf("Security review needed: untrusted context and sensitive files (%s)", [concat(", ", sort(sensitive_files))])
} else := {"state": "success", "reasons": ["Security review recorded"]} if {
	needs_review
	input.approved
}
