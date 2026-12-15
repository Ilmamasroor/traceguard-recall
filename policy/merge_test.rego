package traceguard.merge_test

import rego.v1

issue := {"kind": "ISSUE", "locator": "https://github.com/acme/shop/issues/42", "flagged": false}

test_untrusted_context_in_auth_code_needs_review if {
	d := data.traceguard.merge.decision with input as {"files": ["src/auth/Login.java"], "untrusted_context": [issue], "approved": false}
	d.state == "failure"
}

test_approval_lets_it_through if {
	d := data.traceguard.merge.decision with input as {"files": ["src/auth/Login.java"], "untrusted_context": [issue], "approved": true}
	d.state == "success"
}

test_ordinary_files_pass if {
	d := data.traceguard.merge.decision with input as {"files": ["docs/intro.md"], "untrusted_context": [issue], "approved": false}
	d == {"state": "success", "reasons": []}
}

test_no_untrusted_context_passes if {
	d := data.traceguard.merge.decision with input as {"files": ["src/auth/Login.java"], "untrusted_context": [], "approved": false}
	d.state == "success"
}

test_flagged_source_blocks_even_when_approved if {
	d := data.traceguard.merge.decision with input as {"files": ["docs/intro.md"], "untrusted_context": [object.union(issue, {"flagged": true})], "approved": true}
	d.state == "failure"
}
