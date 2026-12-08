export function BrandMark({ className = 'w-7 h-7' }: { className?: string }) {
  return (
    <svg
      viewBox="0 0 40 40"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className={className}
      aria-hidden="true"
    >
      <path
        d="M20 3L35 11.66V28.34L20 37L5 28.34V11.66L20 3Z"
        fill="#10B981"
      />
      <path
        d="M20 9.2L29.6 14.74V25.26L20 30.8L10.4 25.26V14.74L20 9.2Z"
        className="fill-[#0B0F14]"
      />
      <path d="M20 13.5L25.6 16.8L20 20.1L14.4 16.8L20 13.5Z" fill="#34D399" />
      <path d="M15.4 20.8H24.6L20 27.6L15.4 20.8Z" fill="#10B981" />
    </svg>
  );
}
