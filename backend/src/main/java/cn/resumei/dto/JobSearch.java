package cn.resumei.dto;

/** Bound search fields only. Account scope is resolved by the service. */
public record JobSearch(
    Integer page, int size, String q, String city, int salary, String sort, boolean savedOnly) {}
