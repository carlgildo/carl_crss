package com.cinema.model;

public record SnackOrder(int id, int customerId, String customerUsername, String status, double totalAmount, String createdAt) { }
