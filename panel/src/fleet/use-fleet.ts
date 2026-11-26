import { useQuery } from '@tanstack/react-query'
import { fleet } from '../api/endpoints'

export function useDepots() {
  return useQuery({ queryKey: ['depots'], queryFn: fleet.depots, staleTime: 60_000 })
}

export function useVehicles() {
  return useQuery({ queryKey: ['vehicles'], queryFn: fleet.vehicles, staleTime: 60_000 })
}

export function useDrivers() {
  return useQuery({ queryKey: ['drivers'], queryFn: fleet.drivers, staleTime: 60_000 })
}
