package graphql.authz

import rego.v1

default allow := false

# Resolve the caller's AD groups from the synced directory snapshot.
# Defaults to an empty set if the user has not been synced yet.
user_groups := {g | some g in data.ad_directory.users[input.user.username]}

# Helper predicates for AD security groups
is_gm if {
    "Neo4j-GraphQL-GMs" in user_groups
}

is_player if {
    "Neo4j-GraphQL-Players" in user_groups
}

is_reader if {
    "Neo4j-GraphQL-Readers" in user_groups
}

# Restricted root fields that require GM privileges
restricted_fields := {"secretPlots", "gmNotes"}

# 1. GMs have unrestricted read/write access across all GraphQL operations
allow if {
    is_gm
}

# 2. Players and Readers can execute read-only Query operations on non-restricted fields
allow if {
    input.operation == "Query"
    not input.field in restricted_fields
    any([is_player, is_reader])
}

# 3. Compute the exact visibility statuses allowed for Neo4j Cypher filtering ($allowedStatuses)
allowed_statuses := ["PUBLISHED", "DRAFT", "SECRET"] if {
    is_gm
} else := ["PUBLISHED", "DRAFT"] if {
    is_player
} else := ["PUBLISHED"] if {
    is_reader
} else := []