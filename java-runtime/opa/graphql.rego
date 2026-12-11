package graphql.authz

import rego.v1

default decision := {
    "allow": false,
    "allowAllStatuses": false,
    "deniedStatuses": ["draft", "private", "restricted"],
    "requireOwnerMatch": false,
}

decision := {
    "allow": true,
    "allowAllStatuses": true,
    "deniedStatuses": [],
    "requireOwnerMatch": false,
} if {
    "admin" in input.roles
}

decision := {
    "allow": true,
    "allowAllStatuses": false,
    "deniedStatuses": ["private", "restricted"],
    "requireOwnerMatch": false,
} if {
    not "admin" in input.roles
    "editor" in input.roles
}

decision := {
    "allow": true,
    "allowAllStatuses": false,
    "deniedStatuses": ["draft", "private", "restricted"],
    "requireOwnerMatch": false,
} if {
    not "admin" in input.roles
    not "editor" in input.roles
    "reader" in input.roles
    input.operation == "query"
}
