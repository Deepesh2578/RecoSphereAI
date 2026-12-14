package com.recosherai.identity.persistence;

import java.util.UUID;

public record CategoryRef(UUID id, String slug, String name) {
}
